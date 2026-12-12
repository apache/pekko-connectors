/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * license agreements; and to You under the Apache License, version 2.0:
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * This file is part of the Apache Pekko project, which was derived from Akka.
 */

/*
 * Copyright (C) since 2016 Lightbend Inc. <https://www.lightbend.com>
 */

package org.apache.pekko.stream.connectors.kinesis

import java.nio.charset.StandardCharsets
import java.util.concurrent.CompletableFuture

import org.apache.pekko
import pekko.stream.connectors.kinesis.KinesisErrors.FailurePublishingRecords
import pekko.stream.connectors.kinesis.scaladsl.KinesisFlow
import pekko.stream.connectors.testkit.scaladsl.LogCapturing
import pekko.stream.scaladsl.Keep
import pekko.stream.testkit.scaladsl.{ TestSink, TestSource }
import pekko.stream.testkit.scaladsl.StreamTestKit.assertAllStagesStopped
import pekko.util.ByteString
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.{ verify, when }
import org.mockito.invocation.InvocationOnMock
import org.mockito.stubbing.Answer
import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers
import software.amazon.awssdk.core.SdkBytes
import software.amazon.awssdk.services.kinesis.model._

import scala.jdk.CollectionConverters._

class KinesisFlowSpec extends AnyWordSpec with Matchers with KinesisMock with LogCapturing {

  "KinesisFlow" must {

    "publish records" in assertAllStagesStopped {
      new Settings with KinesisFlowProbe with WithPutRecordsSuccess {
        sourceProbe.sendNext(record)
        sourceProbe.sendNext(record)
        sourceProbe.sendNext(record)
        sourceProbe.sendNext(record)
        sourceProbe.sendNext(record)

        sinkProbe.requestNext() shouldBe publishedRecord
        sinkProbe.requestNext() shouldBe publishedRecord
        sinkProbe.requestNext() shouldBe publishedRecord
        sinkProbe.requestNext() shouldBe publishedRecord
        sinkProbe.requestNext() shouldBe publishedRecord

        sourceProbe.sendComplete()
        sinkProbe.expectComplete()
      }
    }

    "fail when request returns an error" in assertAllStagesStopped {
      new Settings with KinesisFlowProbe with WithPutRecordsFailure {
        sourceProbe.sendNext(record)

        sinkProbe.request(1)
        sinkProbe.expectError(FailurePublishingRecords(requestError))
      }
    }

    "submit records without a caller-supplied partition key" in assertAllStagesStopped {
      new Settings with KinesisFlowProbe with WithPutRecordsSuccess {
        val auto = PutRecordsRequestEntry.builder().data(record.data).build()
        sourceProbe.sendNext(auto)
        sinkProbe.requestNext() shouldBe publishedRecord
        verify(amazonKinesisAsync).putRecords(PutRecordsRequest.builder().streamName(streamName).records(auto).build())
        sourceProbe.sendComplete()
        sinkProbe.expectComplete()
      }
    }

    "count raw data and the UTF-8 partition key towards the byte throttle" in {
      val data = SdkBytes.fromByteBuffer(ByteString("data").asByteBuffer)
      val cases = Seq(
        (null: String) -> 4, "" -> 4, "key" -> 7, "é" -> 6, "水" -> 7, "😀" -> 8,
        "é水😀" -> 13, "😀😀" -> 12,
        // Check the two-/three-byte boundary and keep canonically equivalent keys distinct.
        "\u07ff" -> 6, "\u0800" -> 7, "e\u0301" -> 7, ("水" * 256) -> 772)
      cases.foreach { case (key, expectedBytes) =>
        val record = PutRecordsRequestEntry.builder().partitionKey(key).data(data).build()
        withClue(s"partition key [$key]: ") {
          KinesisFlow.getPayloadByteSize((record, ())) shouldBe expectedBytes
        }
      }
    }

    "match the JDK byte count for unpaired surrogates in partition keys" in {
      val high = Character.MIN_HIGH_SURROGATE
      val low = Character.MIN_LOW_SURROGATE
      val data = SdkBytes.fromByteBuffer(ByteString("data").asByteBuffer)
      val cases = Seq(high.toString, low.toString, s"a${high}é", s"${low}😀", s"${high}${high}${low}", s"😀$high")
      cases.foreach { key =>
        val record = PutRecordsRequestEntry.builder().partitionKey(key).data(data).build()
        KinesisFlow.getPayloadByteSize((record, ())) shouldBe (4 + key.getBytes(StandardCharsets.UTF_8).length)
      }
    }
  }

  "KinesisFlowWithUserContext" must {
    "return token in result" in assertAllStagesStopped {
      new Settings with KinesisFlowWithContextProbe with WithPutRecordsSuccess {
        val records = recordStream.take(5)
        records.foreach(sourceProbe.sendNext)
        val results = for (_ <- 1 to records.size) yield sinkProbe.requestNext()
        results shouldBe resultStream.take(records.size)

        sourceProbe.sendComplete()
        sinkProbe.expectComplete()
      }
    }
  }

  sealed trait Settings {
    val settings: KinesisFlowSettings = KinesisFlowSettings.Defaults
  }

  trait KinesisFlowProbe { self: Settings =>
    val streamName = "stream-name"
    val record =
      PutRecordsRequestEntry
        .builder()
        .partitionKey("partition-key")
        .data(SdkBytes.fromByteBuffer(ByteString("data").asByteBuffer))
        .build()

    val (sourceProbe, sinkProbe) =
      TestSource[PutRecordsRequestEntry]()
        .via(KinesisFlow(streamName, settings))
        .toMat(TestSink[PutRecordsResultEntry]())(Keep.both)
        .run()
  }

  trait KinesisFlowWithContextProbe { self: Settings =>
    val streamName = "stream-name"
    val recordStream = LazyList
      .from(1)
      .map(i =>
        (PutRecordsRequestEntry
            .builder()
            .partitionKey("partition-key")
            .data(SdkBytes.fromByteBuffer(ByteString(i).asByteBuffer))
            .build(),
          i))
    val resultStream = LazyList
      .from(1)
      .map(i => (PutRecordsResultEntry.builder().build(), i))

    val (sourceProbe, sinkProbe) =
      TestSource[(PutRecordsRequestEntry, Int)]()
        .via(KinesisFlow.withContext(streamName, settings))
        .toMat(TestSink())(Keep.both)
        .run()
  }

  trait WithPutRecordsSuccess { self: Settings =>
    val publishedRecord = PutRecordsResultEntry.builder().build()
    when(amazonKinesisAsync.putRecords(any[PutRecordsRequest])).thenAnswer(new Answer[AnyRef] {
      override def answer(invocation: InvocationOnMock) = {
        val request = invocation
          .getArgument[PutRecordsRequest](0)
        val result = PutRecordsResponse
          .builder()
          .failedRecordCount(0)
          .records(request.records.asScala.map(_ => publishedRecord).asJava)
          .build()
        CompletableFuture.completedFuture(result)
      }
    })
  }

  trait WithPutRecordsFailure { self: Settings =>
    val requestError = new RuntimeException("kinesis-error")
    when(amazonKinesisAsync.putRecords(any[PutRecordsRequest])).thenReturn {
      val future = new CompletableFuture[PutRecordsResponse]()
      future.completeExceptionally(requestError)
      future
    }
  }
}

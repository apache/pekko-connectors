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

package org.apache.pekko.stream.connectors.s3.impl

import java.util.concurrent.atomic.{ AtomicBoolean, AtomicInteger }

import org.apache.pekko
import pekko.{ Done, NotUsed }
import pekko.actor.ActorSystem
import pekko.http.scaladsl.model.headers.ByteRange
import pekko.http.scaladsl.model.{ HttpRequest, HttpResponse, StatusCodes }
import pekko.stream.connectors.s3.BucketAccess.{ AccessDenied, AccessGranted, NotExists }
import pekko.stream.connectors.s3.{ ApiVersion, BucketAccess, MemoryBufferType, S3Settings }
import pekko.stream.connectors.testkit.scaladsl.LogCapturing
import pekko.stream.scaladsl.{ Flow, Keep, Sink, Source }
import pekko.stream.testkit.scaladsl.TestSink
import pekko.stream.{ Attributes, SystemMaterializer }
import pekko.testkit.TestKit
import pekko.util.ByteString
import org.scalatest.concurrent.{ IntegrationPatience, ScalaFutures }
import org.scalatest.flatspec.AnyFlatSpecLike
import org.scalatest.matchers.should.Matchers
import org.scalatest.{ BeforeAndAfterAll, PrivateMethodTester }
import software.amazon.awssdk.auth.credentials._
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.regions.providers._

import scala.collection.immutable
import scala.concurrent.{ Future, Promise }
import scala.concurrent.duration._

class S3StreamSpec(_system: ActorSystem)
    extends TestKit(_system)
    with AnyFlatSpecLike
    with Matchers
    with BeforeAndAfterAll
    with PrivateMethodTester
    with ScalaFutures
    with IntegrationPatience
    with LogCapturing {

  import HttpRequests._

  def this() = this(ActorSystem("S3StreamSpec"))

  override protected def afterAll(): Unit = TestKit.shutdownActorSystem(system)

  "Non-ranged downloads" should "have two (host and synthetic raw-request-uri) headers" in {

    val requestHeaders = PrivateMethod[HttpRequest](Symbol("requestHeaders"))
    val credentialsProvider = StaticCredentialsProvider.create(
      AwsBasicCredentials.create(
        "test-Id",
        "test-key"))
    val regionProvider = new AwsRegionProvider {
      def getRegion = Region.US_EAST_1
    }
    val location = S3Location("test-bucket", "test-key")

    implicit val settings: S3Settings =
      S3Settings(MemoryBufferType, credentialsProvider, regionProvider, ApiVersion.ListBucketVersion2, Map.empty)

    val result: HttpRequest = S3Stream.invokePrivate(requestHeaders(getDownloadRequest(location), None))
    result.headers.size shouldBe 2
    result.headers.exists(_.lowercaseName() == "host")
    result.headers.exists(_.lowercaseName() == "raw-request-uri")
  }

  "Ranged downloads" should "have three (host, range and synthetic raw-request-uri) headers" in {

    val requestHeaders = PrivateMethod[HttpRequest](Symbol("requestHeaders"))
    val credentialsProvider =
      StaticCredentialsProvider.create(
        AwsBasicCredentials.create(
          "test-Id",
          "test-key"))
    val regionProvider =
      new AwsRegionProvider {
        def getRegion: Region = Region.US_EAST_1
      }
    val location = S3Location("test-bucket", "test-key")
    val range = ByteRange(1, 4)

    implicit val settings: S3Settings =
      S3Settings(MemoryBufferType, credentialsProvider, regionProvider, ApiVersion.ListBucketVersion2, Map.empty)

    val result: HttpRequest = S3Stream.invokePrivate(requestHeaders(getDownloadRequest(location), Some(range)))
    result.headers.size shouldBe 3
    result.headers.exists(_.lowercaseName() == "host")
    result.headers.exists(_.lowercaseName() == "range")
    result.headers.exists(_.lowercaseName() == "raw-request-uri")

  }

  it should "properly handle input streams, even when empty" in {
    def nonEmptySrc = Source.repeat(ByteString("hello world"))

    nonEmptySrc
      .take(1)
      .via(S3Stream.atLeastOneByteString)
      .toMat(Sink.seq[ByteString])(Keep.right)
      .run()
      .futureValue should equal(Seq(ByteString("hello world")))

    nonEmptySrc
      .take(10)
      .via(S3Stream.atLeastOneByteString)
      .toMat(Sink.seq[ByteString])(Keep.right)
      .run()
      .futureValue should equal(Seq.fill(10)(ByteString("hello world")))

    nonEmptySrc
      .take(0)
      .via(S3Stream.atLeastOneByteString)
      .toMat(Sink.seq[ByteString])(Keep.right)
      .run()
      .futureValue should equal(Seq(ByteString.empty))
  }

  it should "create partitions when object size is not multiple of chunk size" in {
    val chunkSize = 25
    val objectSize = 69L
    val sourceLocation = S3Location("test-bucket", "test-key")

    val partitions: List[CopyPartition] = S3Stream.createPartitions(chunkSize, sourceLocation)(objectSize)
    (partitions should have).length(3)
    partitions should equal(
      List(
        CopyPartition(1, sourceLocation, Some(ByteRange(0, 25))),
        CopyPartition(2, sourceLocation, Some(ByteRange(25, 50))),
        CopyPartition(3, sourceLocation, Some(ByteRange(50, 69)))))
  }

  it should "create partitions when object size is multiple of chunk size" in {
    val chunkSize = 25
    val objectSize = 50L
    val sourceLocation = S3Location("test-bucket", "test-key")

    val partitions: List[CopyPartition] = S3Stream.createPartitions(chunkSize, sourceLocation)(objectSize)
    (partitions should have).length(2)
    partitions should equal(
      List(CopyPartition(1, sourceLocation, Some(ByteRange(0, 25))),
        CopyPartition(2, sourceLocation, Some(ByteRange(25, 50)))))
  }

  it should "partition with object size is equal to 0 should not contain range info" in {
    val chunkSize = 25
    val objectSize = 0L
    val sourceLocation = S3Location("test-bucket", "test-key")

    val partitions: List[CopyPartition] = S3Stream.createPartitions(chunkSize, sourceLocation)(objectSize)
    (partitions should have).length(1)
    partitions should equal(List(CopyPartition(1, sourceLocation)))
  }

  "processCheckIfExistsResponse" should "convert head response to BucketAccess" in {
    def bucketStatusPreparation(response: HttpResponse): Future[BucketAccess] = {
      val testedMethod = PrivateMethod[Future[BucketAccess]](Symbol("processCheckIfExistsResponse"))

      val result: Future[BucketAccess] = S3Stream.invokePrivate(testedMethod(response,
        SystemMaterializer(system).materializer))

      result
    }

    val responseWithOkCode = HttpResponse(
      status = StatusCodes.OK)

    bucketStatusPreparation(responseWithOkCode).futureValue shouldEqual AccessGranted

    val responseWithNotFoundCode = HttpResponse(
      status = StatusCodes.NotFound)

    bucketStatusPreparation(responseWithNotFoundCode).futureValue shouldEqual NotExists

    val responseWithForbiddenCode = HttpResponse(
      status = StatusCodes.Forbidden)

    bucketStatusPreparation(responseWithForbiddenCode).futureValue shouldEqual AccessDenied
  }

  it should "only resolve the default S3 settings once per actor system" in {

    val attr = Attributes()
    val resolveSettings = PrivateMethod[S3Settings](Symbol("resolveSettings"))
    val settings1 = S3Stream.invokePrivate(resolveSettings(attr, system))
    val settings2 = S3Stream.invokePrivate(resolveSettings(attr, system))

    settings1 eq settings2 shouldBe true
  }

  "chunkAndBuffer" should
  "preserve strict chunk order when earlier async chunk buffering finishes slower than later chunks" in {
    val substreamCount = new AtomicInteger(0)
    val firstChunkBuffering = Promise[Done]()
    val releaseFirstChunk = Promise[Done]()
    val secondChunkStarted = new AtomicBoolean(false)

    val delayedFirstChunkBuffer: Flow[ByteString, Chunk, NotUsed] =
      Flow
        .lazyFlow { () =>
          val idx = substreamCount.incrementAndGet()
          if (idx == 2) secondChunkStarted.set(true)
          Flow[ByteString]
            .fold(ByteString.empty)(_ ++ _)
            .mapAsync(1) { bytes =>
              if (idx == 1) {
                firstChunkBuffering.trySuccess(Done)
                releaseFirstChunk.future.map(_ => MemoryChunk(bytes))(system.dispatcher)
              } else {
                Future.successful(MemoryChunk(bytes))
              }
            }
        }
        .mapMaterializedValue(_ => NotUsed)

    val chunk1 = ByteString("0123456789")
    val chunk2 = ByteString("ab")

    val probe = Source(List(chunk1, chunk2))
      .via(S3Stream.chunkAndBuffer(chunkSize = 10, chunkBufferSize = 20, chunkBuffer = delayedFirstChunkBuffer))
      .runWith(TestSink[Chunk]())

    probe.request(2)
    firstChunkBuffering.future.futureValue shouldBe Done
    probe.expectNoMessage(100.millis)
    secondChunkStarted.get() shouldBe false

    releaseFirstChunk.success(Done)

    probe.expectNext() shouldBe MemoryChunk(chunk1)
    probe.expectNext() shouldBe MemoryChunk(chunk2)
    probe.expectComplete()
  }

  it should "drop trailing empty substreams at exact chunk boundaries and emit an empty chunk for empty input" in {
    val exactBoundary = Source.single(ByteString("0123456789"))
      .via(S3Stream.chunkAndBuffer(chunkSize = 10, chunkBufferSize = 20, chunkBuffer = new MemoryBuffer(20)))
      .runWith(Sink.seq)
      .futureValue
    exactBoundary shouldBe Seq(MemoryChunk(ByteString("0123456789")))

    val emptyInput = Source.empty[ByteString]
      .via(S3Stream.chunkAndBuffer(chunkSize = 10, chunkBufferSize = 20, chunkBuffer = new MemoryBuffer(20)))
      .runWith(Sink.seq)
      .futureValue
    emptyInput shouldBe Seq(MemoryChunk(ByteString.empty))
  }

  "chunkAndBufferWithContext" should "preserve strict chunk and context order under delayed async buffering" in {
    val substreamCount = new AtomicInteger(0)
    val firstChunkBuffering = Promise[Done]()
    val releaseFirstChunk = Promise[Done]()
    val secondChunkStarted = new AtomicBoolean(false)

    val delayedFirstChunkBuffer: Flow[(ByteString, String), (Chunk, immutable.Iterable[String]), NotUsed] =
      Flow
        .lazyFlow { () =>
          val idx = substreamCount.incrementAndGet()
          if (idx == 2) secondChunkStarted.set(true)
          Flow[(ByteString, String)]
            .fold((ByteString.empty, Vector.empty[String])) {
              case ((acc, ctxs), (bs, ctx)) =>
                (acc ++ bs, if (ctx != null) ctxs :+ ctx else ctxs)
            }
            .mapAsync(1) {
              case (bytes, ctxs) =>
                val item: (Chunk, immutable.Iterable[String]) = (MemoryChunk(bytes), ctxs)
                if (idx == 1) {
                  firstChunkBuffering.trySuccess(Done)
                  releaseFirstChunk.future.map(_ => item)(system.dispatcher)
                } else {
                  Future.successful(item)
                }
            }
        }
        .mapMaterializedValue(_ => NotUsed)

    val chunk1 = ByteString("0123456789")
    val chunk2 = ByteString("ab")

    val probe = Source(List((chunk1, "ctx-1"), (chunk2, "ctx-2")))
      .via(S3Stream.chunkAndBufferWithContext(chunkSize = 10, chunkBuffer = delayedFirstChunkBuffer))
      .runWith(TestSink[(Chunk, immutable.Iterable[String])]())

    probe.request(2)
    firstChunkBuffering.future.futureValue shouldBe Done
    probe.expectNoMessage(100.millis)
    secondChunkStarted.get() shouldBe false

    releaseFirstChunk.success(Done)

    probe.expectNext() shouldBe ((MemoryChunk(chunk1), Vector("ctx-1")))
    probe.expectNext() shouldBe ((MemoryChunk(chunk2), Vector("ctx-2")))
    probe.expectComplete()
  }
}

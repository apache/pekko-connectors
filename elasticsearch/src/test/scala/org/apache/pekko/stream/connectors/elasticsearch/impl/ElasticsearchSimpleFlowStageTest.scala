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

package org.apache.pekko.stream.connectors.elasticsearch.impl

import org.apache.pekko
import pekko.NotUsed
import pekko.actor.ActorSystem
import pekko.http.scaladsl.{ Http, HttpExt }
import pekko.http.scaladsl.model.{ ContentTypes, HttpEntity, HttpRequest, HttpResponse }
import pekko.http.scaladsl.model.headers.`Raw-Request-URI`
import pekko.http.scaladsl.settings.ServerSettings
import pekko.stream.Materializer
import pekko.stream.connectors.elasticsearch.{ StringMessageWriter, _ }
import pekko.stream.connectors.testkit.scaladsl.LogCapturing
import pekko.stream.scaladsl.Keep
import pekko.stream.testkit.scaladsl.{ TestSink, TestSource }
import pekko.testkit.{ TestKit, TestProbe }
import org.scalatest.BeforeAndAfterAll
import org.scalatest.concurrent.ScalaFutures
import org.scalatest.wordspec.AnyWordSpecLike

import scala.concurrent.ExecutionContext.Implicits.global

class ElasticsearchSimpleFlowStageTest
    extends TestKit(ActorSystem("elasticsearchtest"))
    with AnyWordSpecLike
    with BeforeAndAfterAll
    with ScalaFutures
    with LogCapturing {

  implicit val mat: Materializer = Materializer(system)
  implicit val http: HttpExt = Http()

  val writer: StringMessageWriter = StringMessageWriter.getInstance
  val settings: ElasticsearchWriteSettings = ElasticsearchWriteSettings(
    ElasticsearchConnectionSettings("http://localhost:9202"))
  val dummyMessages: (Seq[WriteMessage[String, NotUsed]], Seq[WriteResult[String, NotUsed]]) = (
    Seq(
      WriteMessage.createIndexMessage("1", """{"foo": "bar"}"""),
      WriteMessage.createIndexMessage("2", """{"foo2": "bar2"}"""),
      WriteMessage.createIndexMessage("3", """{"foo3": "bar3"}""")),
    Seq[WriteResult[String, NotUsed]]())

  "ElasticsearchSimpleFlowStage" when {
    "stream ends" should {
      "emit element only when downstream requests" in {
        val (upstream, downstream) =
          TestSource[(Seq[WriteMessage[String, NotUsed]], Seq[WriteResult[String, NotUsed]])]()
            .via(
              new impl.ElasticsearchSimpleFlowStage[String, NotUsed](
                ElasticsearchParams.V7("es-simple-flow-index"),
                settings,
                writer))
            .toMat(TestSink())(Keep.both)
            .run()

        upstream.sendNext(dummyMessages)
        upstream.sendNext(dummyMessages)
        upstream.sendNext(dummyMessages)
        upstream.sendComplete()

        downstream.request(2)
        downstream.expectNextN(2)
        downstream.request(1)
        downstream.expectNextN(1)
        downstream.expectComplete()
      }
    }
    "the base URL has a path" should {
      def bulkRequestPath(allowExplicitIndex: Boolean, indexName: String = "es-simple-flow-index"): String = {
        val requestPaths = TestProbe()
        val bulkResponse =
          """{"took":1,"errors":false,"items":[""" +
          """{"index":{"_id":"1","status":201}},""" +
          """{"index":{"_id":"2","status":201}},""" +
          """{"index":{"_id":"3","status":201}}]}"""
        val binding = http
          .newServerAt("localhost", 0)
          .withSettings(ServerSettings(system).withRawRequestUriHeader(true))
          .bindSync { (request: HttpRequest) =>
            request.discardEntityBytes()
            requestPaths.ref ! request.header[`Raw-Request-URI`].map(_.uri.takeWhile(_ != '?'))
            HttpResponse(entity = HttpEntity(ContentTypes.`application/json`, bulkResponse))
          }
          .futureValue
        val baseUrl = s"http://localhost:${binding.localAddress.getPort}/elasticsearch"

        try {
          val (upstream, downstream) =
            TestSource[(Seq[WriteMessage[String, NotUsed]], Seq[WriteResult[String, NotUsed]])]()
              .via(
                new impl.ElasticsearchSimpleFlowStage[String, NotUsed](
                  ElasticsearchParams.V7(indexName),
                  settings
                    .withConnection(ElasticsearchConnectionSettings(baseUrl))
                    .withAllowExplicitIndex(allowExplicitIndex),
                  writer))
              .toMat(TestSink())(Keep.both)
              .run()

          upstream.sendNext(dummyMessages)
          upstream.sendComplete()

          downstream.request(1)
          val requestPath = requestPaths.expectMsgType[Option[String]].getOrElse(fail("Missing raw request-target"))
          assert(downstream.expectNext().forall(_.success))
          downstream.expectComplete()
          requestPath
        } finally binding.unbind().futureValue
      }

      "keep that path as a prefix of the bulk endpoint" in {
        assert(bulkRequestPath(allowExplicitIndex = true) == "/elasticsearch/_bulk")
      }

      "keep that path as a prefix of the index specific bulk endpoint" in {
        assert(bulkRequestPath(allowExplicitIndex = false) == "/elasticsearch/es-simple-flow-index/_bulk")
      }

      "send a date-math index expression as a single bulk path segment" in {
        assert(bulkRequestPath(allowExplicitIndex = false, indexName = "<logs-{now/d}>") ==
          "/elasticsearch/%3Clogs-%7Bnow%2Fd%7D%3E/_bulk")
      }

      "send percent sequences in an index name literally" in {
        assert(bulkRequestPath(allowExplicitIndex = false, indexName = "logs%61") == "/elasticsearch/logs%2561/_bulk")
      }
    }
    "client cannot connect to ES" should {
      "stop the stream" in {
        val (upstream, downstream) =
          TestSource[(Seq[WriteMessage[String, NotUsed]], Seq[WriteResult[String, NotUsed]])]()
            .via(
              new impl.ElasticsearchSimpleFlowStage[String, NotUsed](
                ElasticsearchParams.V7("es-simple-flow-index"),
                settings.withConnection(ElasticsearchConnectionSettings("http://wololo:9202")),
                writer))
            .toMat(TestSink())(Keep.both)
            .run()

        upstream.sendNext(dummyMessages)
        upstream.sendComplete()

        downstream.request(1)
        downstream.expectError()
      }
    }
  }

  override def afterAll(): Unit = {
    super.afterAll()
    TestKit.shutdownActorSystem(system)
  }
}

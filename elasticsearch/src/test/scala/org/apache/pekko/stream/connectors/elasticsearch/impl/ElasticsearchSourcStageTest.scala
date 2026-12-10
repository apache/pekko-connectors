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
import pekko.actor.ActorSystem
import pekko.http.scaladsl.{ Http, HttpExt }
import pekko.http.scaladsl.model.{ ContentTypes, HttpEntity, HttpRequest, HttpResponse }
import pekko.http.scaladsl.model.headers.`Raw-Request-URI`
import pekko.http.scaladsl.settings.ServerSettings
import pekko.stream.Materializer
import pekko.stream.connectors.elasticsearch._
import pekko.stream.connectors.testkit.scaladsl.LogCapturing
import pekko.stream.scaladsl.{ Keep, Source }
import pekko.stream.testkit.scaladsl.TestSink
import pekko.testkit.{ TestKit, TestProbe }
import org.scalatest.BeforeAndAfterAll
import org.scalatest.concurrent.ScalaFutures
import org.scalatest.wordspec.AnyWordSpecLike

import scala.concurrent.ExecutionContext.Implicits.global

class ElasticsearchSourcStageTest
    extends TestKit(ActorSystem("elasticsearchSourceStagetest"))
    with AnyWordSpecLike
    with BeforeAndAfterAll
    with ScalaFutures
    with LogCapturing {

  implicit val mat: Materializer = Materializer(system)
  implicit val http: HttpExt = Http()

  "ElasticsearchSourceStage" when {
    "the base URL has a path" should {
      def checkSearchPath(params: ElasticsearchParams, expected: String)(
          settings: ElasticsearchConnectionSettings => SourceSettingsBase[?, ?]): Unit = {
        val requestPaths = TestProbe()
        val binding = http
          .newServerAt("localhost", 0)
          .withSettings(ServerSettings(system).withRawRequestUriHeader(true))
          .bindSync { (request: HttpRequest) =>
            request.discardEntityBytes()
            requestPaths.ref ! request.header[`Raw-Request-URI`].map(_.uri.takeWhile(_ != '?'))
            HttpResponse(entity = HttpEntity(ContentTypes.`application/json`, "{}"))
          }
          .futureValue
        val baseUrl = s"http://localhost:${binding.localAddress.getPort}/elasticsearch"

        try {
          val downstream = Source
            .fromGraph(
              new impl.ElasticsearchSourceStage[String](
                params,
                Map("query" -> """{ "match_all":{}}"""),
                settings(ElasticsearchConnectionSettings(baseUrl)),
                // an empty result ends the stream after the first search request
                (_: String) => ScrollResponse(None, Some(ScrollResult[String](None, Seq.empty)))))
            .toMat(TestSink())(Keep.right)
            .run()

          downstream.request(1)
          requestPaths.expectMsg(Some(expected))
          downstream.expectComplete()
        } finally binding.unbind().futureValue
      }

      "keep that path as a prefix of the search endpoint" in {
        checkSearchPath(ElasticsearchParams.V7("es-simple-flow-index"), "/elasticsearch/es-simple-flow-index/_search")(
          ElasticsearchSourceSettings.apply)
      }

      "send a date-math index expression as a single path segment" in {
        checkSearchPath(ElasticsearchParams.V7("<logs-{now/d}>"), "/elasticsearch/%3Clogs-%7Bnow%2Fd%7D%3E/_search")(
          ElasticsearchSourceSettings.apply)
      }

      "preserve the percent signs of an already encoded date-math index expression" in {
        checkSearchPath(OpensearchParams.V1("%3Clogs-%7Bnow%2Fd%7D%3E"),
          "/elasticsearch/%253Clogs-%257Bnow%252Fd%257D%253E/_search")(OpensearchSourceSettings.apply)
      }

      "send percent sequences in the index and legacy type names literally" in {
        checkSearchPath(ElasticsearchParams.V5("logs%61", "type%62"), "/elasticsearch/logs%2561/type%2562/_search")(
          ElasticsearchSourceSettings(_).withApiVersion(ApiVersion.V5))
      }

      "send a literal percent sequence in an OpenSearch index name" in {
        checkSearchPath(OpensearchParams.V1("logs%61"), "/elasticsearch/logs%2561/_search")(
          OpensearchSourceSettings.apply)
      }
    }
    "client cannot connect to ES" should {
      "stop the stream" in {
        val downstream = Source
          .fromGraph(
            new impl.ElasticsearchSourceStage[String](
              ElasticsearchParams.V7("es-simple-flow-index"),
              Map("query" -> """{ "match_all":{}}"""),
              ElasticsearchSourceSettings(ElasticsearchConnectionSettings("http://wololo:9202")),
              (json: String) => ScrollResponse(Some(json), None)))
          .toMat(TestSink())(Keep.right)
          .run()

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

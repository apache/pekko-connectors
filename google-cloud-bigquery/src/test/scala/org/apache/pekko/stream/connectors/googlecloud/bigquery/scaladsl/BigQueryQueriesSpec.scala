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

package org.apache.pekko.stream.connectors.googlecloud.bigquery.scaladsl

import com.github.pjfanning.pekkohttpjsoniterscala.JsoniterScalaSupport._
import com.github.plokhotnyuk.jsoniter_scala.core.{ writeToString, JsonReader, JsonValueCodec }
import com.github.plokhotnyuk.jsoniter_scala.macros.JsonCodecMaker
import org.apache.pekko
import pekko.actor.ActorSystem
import pekko.stream.connectors.google.auth.NoCredentials
import pekko.stream.connectors.google.{ GoogleAttributes, GoogleSettings }
import pekko.stream.connectors.googlecloud.bigquery.model.JobReference
import pekko.stream.connectors.googlecloud.bigquery.model.QueryResponse
import pekko.stream.connectors.googlecloud.bigquery.scaladsl.jsoniter.BigQueryRootJsonReader
import pekko.stream.connectors.googlecloud.bigquery.{ BigQueryEndpoints, HoverflySupport }
import pekko.stream.scaladsl.Sink
import pekko.testkit.TestKit
import io.specto.hoverfly.junit.core.SimulationSource.dsl
import io.specto.hoverfly.junit.dsl.HoverflyDsl.service
import io.specto.hoverfly.junit.dsl.ResponseCreators.success
import org.scalatest.BeforeAndAfterAll
import org.scalatest.matchers.should.Matchers
import org.scalatest.wordspec.AsyncWordSpecLike

class BigQueryQueriesSpec
    extends TestKit(ActorSystem("BigQueryQueriesSpec"))
    with AsyncWordSpecLike
    with Matchers
    with BeforeAndAfterAll
    with HoverflySupport
    with BigQueryRest
    with BigQueryQueries {

  override def afterAll(): Unit = {
    TestKit.shutdownActorSystem(system)
    super.afterAll()
  }

  // the rows of these tests are JSON strings, rather than rows as BigQuery sends them
  implicit val rowReader: BigQueryRootJsonReader[String] = new BigQueryRootJsonReader[String] {
    override def read(in: JsonReader): String = in.readString(null)
  }

  private val responseCodec: JsonValueCodec[QueryResponse[String]] = JsonCodecMaker.make

  private def json(response: QueryResponse[String]): String = writeToString(response)(responseCodec)

  implicit val settings: GoogleSettings = GoogleSettings().copy(credentials = NoCredentials(""))

  val jobId = "jobId"
  val pageToken = "pageToken"

  val incompleteQuery = QueryResponse[String](
    None,
    JobReference(Some(settings.projectId), Some(jobId), None),
    None,
    None,
    None,
    None,
    false,
    None,
    None,
    None)

  val completeQuery = incompleteQuery.copy[String](
    jobComplete = true,
    rows = Some("firstPage" :: Nil))

  val completeQueryWith2ndPage = completeQuery.copy[String](
    pageToken = Some(pageToken))

  val query2ndPage = completeQuery.copy[String](
    rows = Some("secondPage" :: Nil))

  val completeQueryWithoutJobId = completeQuery.copy[String](
    jobReference = JobReference(None, None, None))

  "BigQueryQueries" should {

    "get query results" when {
      "completes immediately and has one page" in {

        hoverfly.reset()
        hoverfly.simulate(
          dsl(
            service(BigQueryEndpoints.queries(settings.projectId).authority.host.address())
              .post(BigQueryEndpoints.queries(settings.projectId).path.toString)
              .queryParam("prettyPrint", "false")
              .anyBody()
              .willReturn(success(json(completeQuery), "application/json"))))

        query[String]("SQL")
          .addAttributes(GoogleAttributes.settings(settings))
          .runWith(Sink.seq[String])
          .map(_ shouldEqual Seq("firstPage"))
      }

      "completes immediately and has two pages" in {

        hoverfly.reset()
        hoverfly.simulate(
          dsl(
            service(BigQueryEndpoints.queries(settings.projectId).authority.host.address())
              .post(BigQueryEndpoints.queries(settings.projectId).path.toString)
              .queryParam("prettyPrint", "false")
              .anyBody()
              .willReturn(success(json(completeQueryWith2ndPage), "application/json"))
              .get(BigQueryEndpoints.query(settings.projectId, jobId).path.toString)
              .queryParam("pageToken", pageToken)
              .queryParam("prettyPrint", "false")
              .willReturn(success(json(query2ndPage), "application/json"))))

        query[String]("SQL")
          .addAttributes(GoogleAttributes.settings(settings))
          .runWith(Sink.seq[String])
          .map(_ shouldEqual Seq("firstPage", "secondPage"))
      }

      "completes on 2nd attempt and has one page" in {

        hoverfly.reset()
        hoverfly.simulate(
          dsl(
            service(BigQueryEndpoints.queries(settings.projectId).authority.host.address())
              .post(BigQueryEndpoints.queries(settings.projectId).path.toString)
              .queryParam("prettyPrint", "false")
              .anyBody()
              .willReturn(success(json(incompleteQuery), "application/json"))
              .get(BigQueryEndpoints.query(settings.projectId, jobId).path.toString)
              .queryParam("prettyPrint", "false")
              .willReturn(success(json(completeQuery), "application/json"))))

        query[String]("SQL")
          .addAttributes(GoogleAttributes.settings(settings))
          .runWith(Sink.seq[String])
          .map(_ shouldEqual Seq("firstPage"))
      }

      "completes on 2nd attempt and has two pages" in {

        hoverfly.reset()
        hoverfly.simulate(
          dsl(
            service(BigQueryEndpoints.queries(settings.projectId).authority.host.address())
              .post(BigQueryEndpoints.queries(settings.projectId).path.toString)
              .queryParam("prettyPrint", "false")
              .anyBody()
              .willReturn(success(json(incompleteQuery), "application/json"))
              .get(BigQueryEndpoints.query(settings.projectId, jobId).path.toString)
              .queryParam("prettyPrint", "false")
              .willReturn(success(json(completeQueryWith2ndPage), "application/json"))
              .get(BigQueryEndpoints.query(settings.projectId, jobId).path.toString)
              .queryParam("pageToken", pageToken)
              .queryParam("prettyPrint", "false")
              .willReturn(success(json(query2ndPage), "application/json"))))

        query[String]("SQL")
          .addAttributes(GoogleAttributes.settings(settings))
          .runWith(Sink.seq[String])
          .map(_ shouldEqual Seq("firstPage", "secondPage"))
      }

      "completes immediately without job id" in {

        hoverfly.reset()
        hoverfly.simulate(
          dsl(
            service(BigQueryEndpoints.queries(settings.projectId).authority.host.address())
              .post(BigQueryEndpoints.queries(settings.projectId).path.toString)
              .queryParam("prettyPrint", "false")
              .anyBody()
              .willReturn(success(json(completeQueryWithoutJobId), "application/json"))))

        query[String]("SQL")
          .addAttributes(GoogleAttributes.settings(settings))
          .runWith(Sink.seq[String])
          .map(_ shouldEqual Seq("firstPage"))
      }

    }

    "fail" when {

      "parser is broken" in {

        class BrokenParserException extends Exception

        // shadows the reader of the spec
        implicit val rowReader: BigQueryRootJsonReader[String] = new BigQueryRootJsonReader[String] {
          override def read(in: JsonReader): String = throw new BrokenParserException
        }

        hoverfly.reset()
        hoverfly.simulate(
          dsl(
            service(BigQueryEndpoints.queries(settings.projectId).authority.host.address())
              .post(BigQueryEndpoints.queries(settings.projectId).path.toString)
              .queryParam("prettyPrint", "false")
              .anyBody()
              .willReturn(success(json(completeQuery), "application/json"))))

        recoverToSucceededIf[BrokenParserException] {
          query[String]("SQL")
            .addAttributes(GoogleAttributes.settings(settings))
            .runWith(Sink.seq[String])
        }
      }
    }

  }

}

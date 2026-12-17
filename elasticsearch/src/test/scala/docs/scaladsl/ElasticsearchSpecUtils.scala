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

package docs.scaladsl

import org.apache.pekko
import pekko.actor.ActorSystem
import pekko.http.scaladsl.HttpExt
import pekko.http.scaladsl.model.Uri.Path
import pekko.http.scaladsl.model.{ ContentTypes, HttpMethods, HttpRequest, Uri }
import pekko.http.scaladsl.unmarshalling.Unmarshal
import pekko.stream.connectors.elasticsearch.scaladsl.ElasticsearchSource
import pekko.stream.connectors.elasticsearch.{
  ApiVersionBase,
  ElasticsearchConnectionSettings,
  ElasticsearchParams,
  OpensearchApiVersion,
  OpensearchParams,
  SourceSettingsBase
}
import pekko.stream.scaladsl.Sink
import org.scalatest.concurrent.ScalaFutures
import org.scalatest.wordspec.AnyWordSpec

import scala.concurrent.{ ExecutionContext, Future }

trait ElasticsearchSpecUtils { this: AnyWordSpec with ScalaFutures =>
  implicit def system: ActorSystem

  def http: HttpExt

  // #define-class
  import com.github.plokhotnyuk.jsoniter_scala.core._
  import com.github.plokhotnyuk.jsoniter_scala.macros.{ CodecMakerConfig, JsonCodecMaker }

  case class Book(title: String, shouldSkip: Option[Boolean] = None, price: Int = 10)

  implicit val format: JsonValueCodec[Book] = JsonCodecMaker.make(CodecMakerConfig.withTransientDefault(false))
  // #define-class

  private val jsonFieldsCodec: JsonValueCodec[Map[String, String]] = {
    implicit val text: JsonValueCodec[String] = new JsonValueCodec[String] {
      override def decodeValue(in: JsonReader, default: String): String =
        new String(in.readRawValAsBytes(), java.nio.charset.StandardCharsets.UTF_8)
      override def encodeValue(x: String, out: JsonWriter): Unit = throw new UnsupportedOperationException
      override def nullValue: String = null
    }
    JsonCodecMaker.make
  }

  /** The fields of a JSON object, each with its value as JSON text. */
  def jsonFields(json: String): Map[String, String] = readFromString(json)(jsonFieldsCodec)

  def register(connectionSettings: ElasticsearchConnectionSettings,
      indexName: String,
      title: String,
      price: Int): Unit = {
    val request = HttpRequest(HttpMethods.POST)
      .withUri(Uri(connectionSettings.baseUrl).withPath(Path(s"/$indexName/_doc")))
      .withEntity(ContentTypes.`application/json`, s"""{"title": "$title", "price": $price}""")
    http.singleRequest(request).futureValue
  }

  /**
   * Deletes every index the tests created on the server.
   *
   * `DELETE /_all` is refused from Elasticsearch 8 on, where `action.destructive_requires_name`
   * defaults to true, so the indices are listed and deleted by explicit name instead. Both
   * responses are checked, so a cleanup that silently stops working cannot leave documents behind
   * for the next suite to trip over.
   */
  def deleteAllIndices(connectionSettings: ElasticsearchConnectionSettings): Unit = {
    implicit val ec: ExecutionContext = system.dispatcher

    val listRequest = HttpRequest(HttpMethods.GET)
      .withUri(
        Uri(connectionSettings.baseUrl)
          .withPath(Path("/_cat/indices"))
          .withQuery(Uri.Query("h" -> "index")))
    val listResponse = http.singleRequest(listRequest).futureValue
    require(listResponse.status.isSuccess(), s"Failed to list indices: ${listResponse.status}")

    val indices = Unmarshal(listResponse.entity)
      .to[String]
      .futureValue
      .linesIterator
      .map(_.trim)
      // leave the server's own bookkeeping indices alone
      .filter(name => name.nonEmpty && !name.startsWith("."))
      .toList

    if (indices.nonEmpty) {
      val deleteRequest = HttpRequest(HttpMethods.DELETE)
        .withUri(Uri(connectionSettings.baseUrl).withPath(Path("/" + indices.mkString(","))))
      val deleteResponse = http.singleRequest(deleteRequest).futureValue
      require(deleteResponse.status.isSuccess(),
        s"Failed to delete indices ${indices.mkString(", ")}: ${deleteResponse.status}")
    }
  }

  def flushAndRefresh(connectionSettings: ElasticsearchConnectionSettings, indexName: String): Unit = {
    val flushRequest = HttpRequest(HttpMethods.POST)
      .withUri(Uri(connectionSettings.baseUrl).withPath(Path(s"/$indexName/_flush")))
    http.singleRequest(flushRequest).futureValue

    val refreshRequest = HttpRequest(HttpMethods.POST)
      .withUri(Uri(connectionSettings.baseUrl).withPath(Path(s"/$indexName/_refresh")))
    http.singleRequest(refreshRequest).futureValue
  }

  def readTitlesFrom(apiVersion: ApiVersionBase,
      sourceSettings: SourceSettingsBase[?, ?],
      indexName: String): Future[Seq[String]] =
    ElasticsearchSource
      .typed[Book](
        constructElasticsearchParams(indexName, "_doc", apiVersion),
        query = """{"match_all": {}}""",
        settings = sourceSettings)
      .map { message =>
        message.source.title
      }
      .runWith(Sink.seq)

  def insertTestData(connectionSettings: ElasticsearchConnectionSettings): Unit = {
    register(connectionSettings, "source", "Akka in Action", 10)
    register(connectionSettings, "source", "Programming in Scala", 20)
    register(connectionSettings, "source", "Learning Scala", 10)
    register(connectionSettings, "source", "Scala for Spark in Production", 5)
    register(connectionSettings, "source", "Scala Puzzlers", 10)
    register(connectionSettings, "source", "Effective Akka", 10)
    register(connectionSettings, "source", "Akka Concurrency", 10)
    flushAndRefresh(connectionSettings, "source")
  }

  def constructElasticsearchParams(indexName: String,
      typeName: String,
      apiVersion: ApiVersionBase): ElasticsearchParams = {
    if (apiVersion == pekko.stream.connectors.elasticsearch.ApiVersion.V5) {
      ElasticsearchParams.V5(indexName, typeName)
    } else if (apiVersion == pekko.stream.connectors.elasticsearch.ApiVersion.V7) {
      ElasticsearchParams.V7(indexName)
    } else if (apiVersion == pekko.stream.connectors.elasticsearch.ApiVersion.V8) {
      ElasticsearchParams.V8(indexName)
    } else if (apiVersion == pekko.stream.connectors.elasticsearch.ApiVersion.V9) {
      ElasticsearchParams.V9(indexName)
    } else if (apiVersion == OpensearchApiVersion.V1) {
      OpensearchParams.V1(indexName)
    } else {
      throw new IllegalArgumentException(s"API version $apiVersion is not supported")
    }
  }
}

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

package org.apache.pekko.stream.connectors.elasticsearch.scaladsl

import org.apache.pekko
import pekko.NotUsed
import pekko.actor.ActorSystem
import pekko.http.scaladsl.{ Http, HttpExt }
import pekko.stream.connectors.elasticsearch.{ impl, _ }
import pekko.stream.scaladsl.Source
import com.github.plokhotnyuk.jsoniter_scala.core.{ readFromArray, readFromString, JsonValueCodec }

import scala.concurrent.ExecutionContextExecutor

/**
 * Scala API to create Elasticsearch sources.
 */
object ElasticsearchSource {

  /**
   * Creates a [[pekko.stream.scaladsl.Source]] from Elasticsearch that streams [[ReadResult]]s
   * of the JSON text of the documents.
   * Alias of `create`.
   */
  def apply(
      elasticsearchParams: ElasticsearchParams,
      query: String,
      settings: SourceSettingsBase[?, ?]): Source[ReadResult[String], NotUsed] =
    create(elasticsearchParams, query, settings)

  /**
   * Creates a [[pekko.stream.scaladsl.Source]] from Elasticsearch that streams [[ReadResult]]s
   * of the JSON text of the documents.
   * Alias of `create`.
   *
   * Example of searchParams-usage:
   *  Map( "query" -> """{"match_all": {}}""" )
   *  Map( "query" -> """{"match_all": {}}""", "_source" -> """ ["fieldToInclude", "anotherFieldToInclude"] """ )
   */
  def apply(elasticsearchParams: ElasticsearchParams,
      searchParams: Map[String, String],
      settings: SourceSettingsBase[?, ?]): Source[ReadResult[String], NotUsed] =
    create(elasticsearchParams, searchParams, settings)

  /**
   * Creates a [[pekko.stream.scaladsl.Source]] from Elasticsearch that streams [[ReadResult]]s
   * of the JSON text of the documents.
   */
  def create(elasticsearchParams: ElasticsearchParams,
      query: String,
      settings: SourceSettingsBase[?, ?]): Source[ReadResult[String], NotUsed] =
    create(elasticsearchParams, Map("query" -> query), settings)

  /**
   * Creates a [[pekko.stream.scaladsl.Source]] from Elasticsearch that streams [[ReadResult]]s
   * of the JSON text of the documents.
   *
   * Example of searchParams-usage:
   *  Map( "query" -> """{"match_all": {}}""" )
   *  Map( "query" -> """{"match_all": {}}""", "_source" -> """ ["fieldToInclude", "anotherFieldToInclude"] """ )
   */
  def create(elasticsearchParams: ElasticsearchParams,
      searchParams: Map[String, String],
      settings: SourceSettingsBase[?, ?]): Source[ReadResult[String], NotUsed] =
    Source
      .fromMaterializer { (mat, _) =>
        implicit val system: ActorSystem = mat.system
        implicit val http: HttpExt = Http()
        implicit val ec: ExecutionContextExecutor = mat.executionContext

        val sourceStage = new impl.ElasticsearchSourceStage(
          elasticsearchParams,
          searchParams,
          settings,
          new JsoniterScalaReader[String]()(impl.ElasticsearchJson.textCodec))

        Source.fromGraph(sourceStage)
      }
      .mapMaterializedValue(_ => NotUsed)

  /**
   * Creates a [[pekko.stream.scaladsl.Source]] from Elasticsearch that streams [[ReadResult]]s of type `T`
   * converted by a jsoniter-scala codec
   */
  def typed[T](elasticsearchParams: ElasticsearchParams, query: String, settings: SourceSettingsBase[?, ?])(
      implicit codec: JsonValueCodec[T]): Source[ReadResult[T], NotUsed] =
    typed(elasticsearchParams, Map("query" -> query), settings)

  /**
   * Creates a [[pekko.stream.scaladsl.Source]] from Elasticsearch that streams [[ReadResult]]s of type `T`
   * converted by a jsoniter-scala codec
   *
   * Example of searchParams-usage:
   *  Map( "query" -> """{"match_all": {}}""" )
   *  Map( "query" -> """{"match_all": {}}""", "_source" -> """ ["fieldToInclude", "anotherFieldToInclude"] """ )
   */
  def typed[T](elasticsearchParams: ElasticsearchParams,
      searchParams: Map[String, String],
      settings: SourceSettingsBase[?, ?])(
      implicit codec: JsonValueCodec[T]): Source[ReadResult[T], NotUsed] =
    Source
      .fromMaterializer { (mat, _) =>
        implicit val system: ActorSystem = mat.system
        implicit val http: HttpExt = Http()
        implicit val ec: ExecutionContextExecutor = mat.executionContext

        Source.fromGraph(
          new impl.ElasticsearchSourceStage(elasticsearchParams,
            searchParams,
            settings,
            new JsoniterScalaReader[T]()(codec)))
      }
      .mapMaterializedValue(_ => NotUsed)

  private final class JsoniterScalaReader[T](implicit codec: JsonValueCodec[T]) extends impl.MessageReader[T] {

    override def convert(json: String): impl.ScrollResponse[T] = {
      val response = readFromString[impl.ElasticsearchJson.SearchResponse](json)
      response.error match {
        case Some(error) =>
          impl.ScrollResponse(Some(error.toString), None)
        case None =>
          val hits = response.hits.getOrElse(throw new NoSuchElementException("key not found: hits")).hits
          val messages = hits.map { hit =>
            new ReadResult(hit._id, readFromArray[T](hit._source.bytes), hit._version)
          }
          impl.ScrollResponse(None, Some(impl.ScrollResult(response._scroll_id, messages)))
      }
    }

  }

}

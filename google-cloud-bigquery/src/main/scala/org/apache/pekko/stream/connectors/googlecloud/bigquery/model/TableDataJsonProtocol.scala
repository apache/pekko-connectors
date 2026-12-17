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

package org.apache.pekko.stream.connectors.googlecloud.bigquery.model

import org.apache.pekko
import pekko.stream.connectors.google.scaladsl.Paginated
import RestJsonCodecs._
import pekko.stream.connectors.googlecloud.bigquery.scaladsl.jsoniter.{
  BigQueryRootCodecs,
  BigQueryRootJsonReader,
  BigQueryRootJsonWriter
}
import com.fasterxml.jackson.annotation.JsonInclude.Include
import com.fasterxml.jackson.annotation._
import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import com.github.plokhotnyuk.jsoniter_scala.macros.{ CodecMakerConfig, JsonCodecMaker }

import java.{ lang, util }
import scala.annotation.nowarn
import scala.annotation.unchecked.uncheckedVariance
import scala.jdk.CollectionConverters._
import scala.jdk.OptionConverters._

/**
 * TableDataListResponse model
 * @see [[https://cloud.google.com/bigquery/docs/reference/rest/v2/tabledata/list#response-body BigQuery reference]]
 *
 * @param totalRows total rows of the entire table
 * @param pageToken a token indicates from where we should start the next read
 * @param rows repeated rows as result
 * @tparam T the data model of each row
 */
@JsonIgnoreProperties(ignoreUnknown = true)
final case class TableDataListResponse[+T] private[bigquery] (totalRows: Long, pageToken: Option[String],
    rows: Option[Seq[T]]) {

  @nowarn("msg=never used")
  @JsonCreator
  private def this(@JsonProperty(value = "totalRows", required = true) totalRows: String,
      @JsonProperty("pageToken") pageToken: String,
      @JsonProperty("rows") rows: util.List[T]) =
    this(totalRows.toLong, Option(pageToken), Option(rows).map(_.asScala.toList))

  def getTotalRows = totalRows
  def getPageToken = pageToken.toJava
  def getRows: util.Optional[util.List[T] @uncheckedVariance] = rows.map(_.asJava).toJava

  def withTotalRows(totalRows: Long) =
    copy(totalRows = totalRows)

  def withPageToken(pageToken: Option[String]) =
    copy(pageToken = pageToken)
  def withPageToken(pageToken: util.Optional[String]) =
    copy(pageToken = pageToken.toScala)

  def withRows[S >: T](rows: Option[Seq[S]]) =
    copy(rows = rows)
  def withRows(rows: util.Optional[util.List[T] @uncheckedVariance]) =
    copy(rows = rows.toScala.map(_.asScala.toList))
}

object TableDataListResponse {

  /**
   * Java API: TableDataListResponse model
   * @see [[https://cloud.google.com/bigquery/docs/reference/rest/v2/tabledata/list#response-body BigQuery reference]]
   *
   * @param totalRows total rows of the entire table
   * @param pageToken a token indicates from where we should start the next read
   * @param rows repeated rows as result
   * @tparam T the data model of each row
   * @return a [[TableDataListResponse]]
   */
  def create[T](totalRows: Long, pageToken: util.Optional[String], rows: util.Optional[util.List[T]]) =
    TableDataListResponse(totalRows, pageToken.toScala, rows.toScala.map(_.asScala.toList))

  implicit def reader[T](
      implicit reader: BigQueryRootJsonReader[T]): JsonValueCodec[TableDataListResponse[T]] = {
    implicit val rowCodec: JsonValueCodec[T] = BigQueryRootCodecs.reading(reader)
    JsonCodecMaker.make[TableDataListResponse[T]](
      CodecMakerConfig.withTransientEmpty(false).withRequireCollectionFields(true))
  }
  implicit val paginated: Paginated[TableDataListResponse[Any]] = _.pageToken
}

/**
 * TableDataInsertAllRequest model
 * @see [[https://cloud.google.com/bigquery/docs/reference/rest/v2/tabledata/insertAll#request-body BigQuery reference]]
 *
 * @param skipInvalidRows insert all valid rows of a request, even if invalid rows exist
 * @param ignoreUnknownValues accept rows that contain values that do not match the schema
 * @param templateSuffix if specified, treats the destination table as a base template, and inserts the rows into an instance table named "{destination}{templateSuffix}"
 * @param rows the rows to insert
 * @tparam T the data model of each row
 */
@JsonInclude(Include.NON_NULL)
final case class TableDataInsertAllRequest[+T] private[bigquery] (skipInvalidRows: Option[Boolean],
    ignoreUnknownValues: Option[Boolean],
    templateSuffix: Option[String],
    rows: Seq[Row[T]]) {

  @JsonIgnore def getSkipInvalidRows = skipInvalidRows.map(lang.Boolean.valueOf).toJava
  @JsonIgnore def getIgnoreUnknownValues = ignoreUnknownValues.map(lang.Boolean.valueOf).toJava
  @JsonIgnore def getTemplateSuffix = templateSuffix.toJava
  def getRows: util.List[Row[T] @uncheckedVariance] = rows.asJava

  @nowarn("msg=never used")
  @JsonGetter("skipInvalidRows")
  private def skipInvalidRowsOrNull = skipInvalidRows.map(lang.Boolean.valueOf).orNull
  @nowarn("msg=never used")
  @JsonGetter("ignoreUnknownValues")
  private def ignoreUnknownValuesOrNull = ignoreUnknownValues.map(lang.Boolean.valueOf).orNull
  @nowarn("msg=never used")
  @JsonGetter("templateSuffix")
  private def templateSuffixOrNull = templateSuffix.orNull

  def withSkipInvalidRows(skipInvalidRows: Option[Boolean]) =
    copy(skipInvalidRows = skipInvalidRows)
  def withSkipInvalidRows(skipInvalidRows: util.Optional[lang.Boolean]) =
    copy(skipInvalidRows = skipInvalidRows.toScala.map(_.booleanValue))

  def withIgnoreUnknownValues(ignoreUnknownValues: Option[Boolean]) =
    copy(ignoreUnknownValues = ignoreUnknownValues)
  def withIgnoreUnknownValues(ignoreUnknownValues: util.Optional[lang.Boolean]) =
    copy(ignoreUnknownValues = ignoreUnknownValues.toScala.map(_.booleanValue))

  def withTemplateSuffix(templateSuffix: Option[String]) =
    copy(templateSuffix = templateSuffix)
  def withTemplateSuffix(templateSuffix: util.Optional[String]) =
    copy(templateSuffix = templateSuffix.toScala)

  def withRows[S >: T](rows: Seq[Row[S]]) =
    copy(rows = rows)
  def withRows(rows: util.List[Row[T] @uncheckedVariance]) =
    copy(rows = rows.asScala.toList)
}

object TableDataInsertAllRequest {

  /**
   * Java API: TableDataInsertAllRequest model
   * @see [[https://cloud.google.com/bigquery/docs/reference/rest/v2/tabledata/insertAll#request-body BigQuery reference]]
   *
   * @param skipInvalidRows insert all valid rows of a request, even if invalid rows exist
   * @param ignoreUnknownValues accept rows that contain values that do not match the schema
   * @param templateSuffix if specified, treats the destination table as a base template, and inserts the rows into an instance table named "{destination}{templateSuffix}"
   * @param rows the rows to insert
   * @tparam T the data model of each row
   * @return a [[TableDataInsertAllRequest]]
   */
  def create[T](skipInvalidRows: util.Optional[lang.Boolean],
      ignoreUnknownValues: util.Optional[lang.Boolean],
      templateSuffix: util.Optional[String],
      rows: util.List[Row[T]]) =
    TableDataInsertAllRequest(
      skipInvalidRows.toScala.map(_.booleanValue),
      ignoreUnknownValues.toScala.map(_.booleanValue),
      templateSuffix.toScala,
      rows.asScala.toList)

  implicit def writer[T](
      implicit writer: BigQueryRootJsonWriter[T]): JsonValueCodec[TableDataInsertAllRequest[T]] = {
    implicit val rowCodec: JsonValueCodec[T] = BigQueryRootCodecs.writing(writer)
    JsonCodecMaker.make[TableDataInsertAllRequest[T]](
      CodecMakerConfig.withTransientEmpty(false).withRequireCollectionFields(true))
  }
}

/**
 * Row model
 * @see [[https://cloud.google.com/bigquery/docs/reference/rest/v2/tabledata/insertAll#request-body BigQuery reference]]
 *
 * @param insertId a unique ID for deduplication
 * @param json the record this row contains
 * @tparam T the data model of the record
 */
final case class Row[+T] private[bigquery] (insertId: Option[String], json: T) {

  def getInsertId = insertId.toJava
  def getJson = json

  def withInsertId(insertId: Option[String]) =
    copy(insertId = insertId)
  def withInsertId(insertId: util.Optional[String]) =
    copy(insertId = insertId.toScala)

  def withJson[U >: T](json: U): Row[U] =
    copy(json = json)
}

object Row {

  /**
   * Java API: Row model
   * @see [[https://cloud.google.com/bigquery/docs/reference/rest/v2/tabledata/insertAll#request-body BigQuery reference]]
   *
   * @param insertId a unique ID for deduplication
   * @param json the record this row contains
   * @tparam T the data model of the record
   * @return a [[Row]]
   */
  def create[T](insertId: util.Optional[String], json: T) =
    Row(insertId.toScala, json)
}

/**
 * TableDataInsertAllResponse model
 * @see [[https://cloud.google.com/bigquery/docs/reference/rest/v2/tabledata/insertAll#response-body BigQuery reference]]
 */
final case class TableDataInsertAllResponse private[bigquery] (insertErrors: Option[Seq[InsertError]]) {
  def getInsertErrors = insertErrors.map(_.asJava).toJava

  def withInsertErrors(insertErrors: Option[Seq[InsertError]]) =
    copy(insertErrors = insertErrors)

  def withInsertErrors(insertErrors: util.Optional[util.List[InsertError]]) =
    copy(insertErrors = insertErrors.toScala.map(_.asScala.toList))
}

object TableDataInsertAllResponse {

  /**
   * Java API: TableDataInsertAllResponse model
   * @see [[https://cloud.google.com/bigquery/docs/reference/rest/v2/tabledata/insertAll#response-body BigQuery reference]]
   */
  def create(insertErrors: util.Optional[util.List[InsertError]]) =
    TableDataInsertAllResponse(insertErrors.toScala.map(_.asScala.toList))

  implicit val format: JsonValueCodec[TableDataInsertAllResponse] =
    JsonCodecMaker.make(CodecMakerConfig.withTransientEmpty(false).withRequireCollectionFields(true))
}

/**
 * InsertError model
 * @see [[https://cloud.google.com/bigquery/docs/reference/rest/v2/tabledata/insertAll#response-body BigQuery reference]]
 */
final case class InsertError private[bigquery] (index: Int, errors: Option[Seq[ErrorProto]]) {
  def getIndex = index
  def getErrors = errors.map(_.asJava).toJava

  def withIndex(index: Int) =
    copy(index = index)

  def withErrors(errors: Option[Seq[ErrorProto]]) =
    copy(errors = errors)
  def withErrors(errors: util.Optional[util.List[ErrorProto]]) =
    copy(errors = errors.toScala.map(_.asScala.toList))
}

object InsertError {

  /**
   * Java API: InsertError model
   * @see [[https://cloud.google.com/bigquery/docs/reference/rest/v2/tabledata/insertAll#response-body BigQuery reference]]
   */
  def create(index: Int, errors: util.Optional[util.List[ErrorProto]]) =
    InsertError(index, errors.toScala.map(_.asScala.toList))

  implicit val format: JsonValueCodec[InsertError] =
    JsonCodecMaker.make(CodecMakerConfig.withTransientEmpty(false).withRequireCollectionFields(true))
}

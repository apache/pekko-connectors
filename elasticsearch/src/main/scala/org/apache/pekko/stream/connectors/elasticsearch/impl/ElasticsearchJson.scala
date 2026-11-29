/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements. See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.apache.pekko.stream.connectors.elasticsearch.impl

import java.nio.charset.StandardCharsets.UTF_8

import scala.collection.immutable

import com.github.plokhotnyuk.jsoniter_scala.core._
import com.github.plokhotnyuk.jsoniter_scala.macros.{ CodecMakerConfig, JsonCodecMaker }
import org.apache.pekko.annotation.InternalApi

/**
 * INTERNAL API
 *
 * The JSON of the Elasticsearch REST API, as far as the connector reads and writes it.
 */
@InternalApi
private[elasticsearch] object ElasticsearchJson {

  /** JSON that is kept as the bytes it was sent as, rather than as a value of a model. */
  final class RawJson(val bytes: Array[Byte]) {
    override def toString: String = new String(bytes, UTF_8)
  }

  implicit val rawJsonCodec: JsonValueCodec[RawJson] = new JsonValueCodec[RawJson] {
    override def decodeValue(in: JsonReader, default: RawJson): RawJson = new RawJson(in.readRawValAsBytes())
    override def encodeValue(x: RawJson, out: JsonWriter): Unit = out.writeRawVal(x.bytes)
    override def nullValue: RawJson = null
  }

  /** A codec for JSON that is passed on as the text that Elasticsearch sent. */
  val textCodec: JsonValueCodec[String] = new JsonValueCodec[String] {
    override def decodeValue(in: JsonReader, default: String): String = new String(in.readRawValAsBytes(), UTF_8)
    override def encodeValue(x: String, out: JsonWriter): Unit = out.writeRawVal(x.getBytes(UTF_8))
    override def nullValue: String = null
  }

  final case class Hit(_id: String, _source: RawJson, _version: Option[Long])
  final case class Hits(hits: immutable.Seq[Hit])
  final case class SearchResponse(error: Option[RawJson], _scroll_id: Option[String], hits: Option[Hits])

  final case class BulkItem(error: Option[RawJson])
  final case class BulkResponse(items: immutable.Seq[Map[String, BulkItem]])

  final case class ErrorDetails(reason: Option[String])

  implicit val searchResponseCodec: JsonValueCodec[SearchResponse] =
    JsonCodecMaker.make(CodecMakerConfig.withTransientEmpty(false).withRequireCollectionFields(true))
  implicit val bulkResponseCodec: JsonValueCodec[BulkResponse] =
    JsonCodecMaker.make(CodecMakerConfig.withTransientEmpty(false).withRequireCollectionFields(true))
  implicit val errorDetailsCodec: JsonValueCodec[ErrorDetails] = JsonCodecMaker.make
  implicit val stringMapCodec: JsonValueCodec[Map[String, String]] = JsonCodecMaker.make
  private val stringCodec: JsonValueCodec[String] = JsonCodecMaker.make

  /** The text as a JSON string, quoted and escaped. */
  def quote(text: String): String = writeToString(text)(stringCodec)

  /**
   * A JSON object of the fields, of which the values are either text or numbers. Of the fields that have
   * the same name, the last one is the one that is written.
   */
  def obj(fields: Seq[(String, Any)]): String =
    immutable
      .ListMap(fields: _*)
      .map {
        case (name, value) =>
          val json = value match {
            case text: String => quote(text)
            case number: Long => number.toString
            case raw: RawJson => raw.toString
            case other        => throw new IllegalArgumentException(s"unsupported value: $other")
          }
          s"${quote(name)}:$json"
      }
      .mkString("{", ",", "}")

  private val skippingCodec: JsonValueCodec[Unit] = new JsonValueCodec[Unit] {
    override def decodeValue(in: JsonReader, default: Unit): Unit = in.skip()
    override def encodeValue(x: Unit, out: JsonWriter): Unit = out.writeNull()
    override def nullValue: Unit = ()
  }

  /**
   * The JSON document on a single line, as the bulk API takes a document per line. Fails if the text
   * is not JSON.
   */
  def singleLine(json: String): RawJson = {
    val bytes = json.getBytes(UTF_8)
    readFromArray(bytes)(skippingCodec)
    val out = new java.io.ByteArrayOutputStream(bytes.length)
    var inString = false
    var escaped = false
    var i = 0
    while (i < bytes.length) {
      val b = bytes(i)
      if (inString) {
        out.write(b.toInt)
        if (escaped) escaped = false
        else if (b == '\\') escaped = true
        else if (b == '"') inString = false
      } else if (b == '"') {
        inString = true
        out.write(b.toInt)
      } else if (b != ' ' && b != '\n' && b != '\r' && b != '\t') out.write(b.toInt)
      i += 1
    }
    new RawJson(out.toByteArray)
  }
}

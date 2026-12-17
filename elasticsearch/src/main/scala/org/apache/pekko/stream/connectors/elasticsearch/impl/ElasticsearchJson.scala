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

  /** A line of a bulk request: what to do, and the fields that say to which document. */
  final case class Action(command: String, fields: Seq[(String, Any)])

  /**
   * Writes an action as `{"command":{"field":value}}`, of which the values are either text or numbers.
   * Of the fields that have the same name, the last one is the one that is written.
   */
  private val actionCodec: JsonValueCodec[Action] = new JsonValueCodec[Action] {
    override def decodeValue(in: JsonReader, default: Action): Action = throw new UnsupportedOperationException
    override def encodeValue(x: Action, out: JsonWriter): Unit = {
      out.writeObjectStart()
      out.writeKey(x.command)
      out.writeObjectStart()
      val fields = x.fields.toIndexedSeq
      var i = 0
      while (i < fields.length) {
        val name = fields(i)._1
        if (fields.lastIndexWhere(_._1 == name) == i) {
          out.writeKey(name)
          fields(i)._2 match {
            case text: String => out.writeVal(text)
            case number: Long => out.writeVal(number)
            case other        => throw new IllegalArgumentException(s"unsupported value: $other")
          }
        }
        i += 1
      }
      out.writeObjectEnd()
      out.writeObjectEnd()
    }
    override def nullValue: Action = null
  }

  def actionLine(command: String, fields: Seq[(String, Any)]): String =
    writeToString(Action(command, fields))(actionCodec)

  private val skippingCodec: JsonValueCodec[Unit] = new JsonValueCodec[Unit] {
    override def decodeValue(in: JsonReader, default: Unit): Unit = in.skip()
    override def encodeValue(x: Unit, out: JsonWriter): Unit = out.writeNull()
    override def nullValue: Unit = ()
  }

  /**
   * The JSON document on a single line, as the bulk API takes a document per line. Fails if the text
   * is not JSON.
   */
  def singleLine(json: String): String = {
    readFromString(json)(skippingCodec)
    // JSON has no line breaks within its strings, so those that are there are between its tokens
    if (hasLineBreak(json)) json.filter(c => c != '\n' && c != '\r') else json
  }

  private def hasLineBreak(text: String): Boolean = {
    val length = text.length
    var i = 0
    while (i < length) {
      val c = text.charAt(i)
      if (c == '\n' || c == '\r') return true
      i += 1
    }
    false
  }
}

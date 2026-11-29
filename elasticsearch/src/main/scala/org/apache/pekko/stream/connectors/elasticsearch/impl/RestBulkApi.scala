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
import pekko.annotation.InternalApi
import pekko.stream.connectors.elasticsearch.Operation.{ Create, Delete, Index, Nop, Update, Upsert }
import pekko.stream.connectors.elasticsearch.{ WriteMessage, WriteResult }
import com.github.plokhotnyuk.jsoniter_scala.core.readFromString

import scala.collection.immutable

/**
 * Internal API.
 */
@InternalApi
private[impl] abstract class RestBulkApi[T, C] {

  def toJson(messages: Seq[WriteMessage[T, C]]): String

  def toWriteResults(messages: Seq[WriteMessage[T, C]],
      jsonString: String): Seq[WriteResult[T, C]] = {
    // If some commands in bulk request failed, pass failed messages to follows.
    val items = readFromString[ElasticsearchJson.BulkResponse](jsonString).items
    buildMessageResults(items, messages)
  }

  def optionalString(fieldName: String, value: Option[String]): Option[(String, Any)] =
    value.map(v => fieldName -> v)

  def optionalNumber(fieldName: String, value: Option[Long]): Option[(String, Any)] =
    value.map(v => fieldName -> v)

  /** The line of the bulk request that says what to do with the document on the next line. */
  def actionLine(command: String, fields: Seq[(String, Any)]): String =
    s"{${ElasticsearchJson.quote(command)}:${ElasticsearchJson.obj(fields)}}"

  def messageToJson(message: WriteMessage[T, C], messageSource: String): String = message.operation match {
    case Index | Create => s"\n$messageSource"
    case Upsert         => s"\n{\"doc\":${ElasticsearchJson.singleLine(messageSource)},\"doc_as_upsert\":true}"
    case Update         => s"\n{\"doc\":${ElasticsearchJson.singleLine(messageSource)}}"
    case Delete         => ""
    case Nop            => ""
  }

  def constructSharedFields(message: WriteMessage[T, C]): Seq[(String, Any)]

  /** NOPs don't come back so slip them into the results like this: */
  private def buildMessageResults(items: immutable.Seq[Map[String, ElasticsearchJson.BulkItem]],
      messages: Seq[WriteMessage[T, C]]): Seq[WriteResult[T, C]] = {
    val ret = new immutable.VectorBuilder[WriteResult[T, C]]
    ret.sizeHint(messages)
    val itemsIter = items.iterator
    messages.foreach { message =>
      if (message.operation == Nop) {
        // client just wants to pass-through:
        ret += new WriteResult(message, None)
      } else {
        if (itemsIter.hasNext) {
          // good message
          val command = message.operation.command
          val res = itemsIter.next()(command)
          val error: Option[String] = res.error.map(_.toString)
          ret += new WriteResult(message, error)
        } else {
          // error?
          ret += new WriteResult(message, None)
        }
      }
    }
    ret.result()
  }
}

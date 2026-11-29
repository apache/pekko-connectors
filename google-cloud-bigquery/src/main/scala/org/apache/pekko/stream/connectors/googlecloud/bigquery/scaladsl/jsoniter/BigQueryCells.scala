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

package org.apache.pekko.stream.connectors.googlecloud.bigquery.scaladsl.jsoniter

import com.github.plokhotnyuk.jsoniter_scala.core.JsonReader

/**
 * The parts of the JSON of a BigQuery table that the formats have in common.
 */
private[jsoniter] object BigQueryCells {

  /** Whether the next value is a JSON string; BigQuery sends most of its values as one. */
  def isString(in: JsonReader): Boolean = {
    val token = in.nextToken()
    in.rollbackToken()
    token == '"'
  }

  /** Whether the next value is `null`, which is then read. */
  def isNull(in: JsonReader): Boolean =
    if (in.isNextToken('n')) {
      in.readNullOrError((), "expected null")
      true
    } else {
      in.rollbackToken()
      false
    }

  /** A number that is either a JSON number or a JSON string. */
  def readNumber(in: JsonReader, expected: String): BigDecimal =
    if (isString(in)) {
      val text = in.readString(null)
      try BigDecimal(text)
      catch {
        case _: NumberFormatException => in.decodeError(s"Expected $expected as number or string")
      }
    } else in.readBigDecimal(null)

  def readString(in: JsonReader, expected: String): String =
    if (isString(in)) in.readString(null) else in.decodeError(s"Expected $expected as string")

  /** The value of the field of an object, of which the other fields are skipped. */
  def readField[T](in: JsonReader, name: String)(read: => T): T = {
    if (!in.isNextToken('{')) in.decodeError("expected '{'")
    var result = null.asInstanceOf[T]
    var found = false
    if (!in.isNextToken('}')) {
      in.rollbackToken()
      while ({
        if (in.readKeyAsString() == name && !found) {
          result = read
          found = true
        } else in.skip()
        in.isNextToken(',')
      }) ()
      if (!in.isCurrentToken('}')) in.objectEndOrCommaError()
    }
    if (found) result else in.decodeError(s"Object is missing required member '$name'")
  }

  /** The cells of an array, each of which is the `v` of an object. */
  def readCells[T](in: JsonReader)(implicit reader: BigQueryJsonReader[T]): Vector[T] = {
    if (!in.isNextToken('[')) in.decodeError("expected '['")
    val cells = Vector.newBuilder[T]
    if (!in.isNextToken(']')) {
      in.rollbackToken()
      while ({
        cells += readField(in, "v")(reader.read(in))
        in.isNextToken(',')
      }) ()
      if (!in.isCurrentToken(']')) in.arrayEndOrCommaError()
    }
    cells.result()
  }

  /** The cells of a row, which are read one after the other. */
  final class Row(in: JsonReader) {
    private var first = true

    def next[T](fieldName: String)(implicit reader: BigQueryJsonReader[T]): T = {
      val present = if (first) {
        first = false
        if (in.isNextToken(']')) false
        else {
          in.rollbackToken()
          true
        }
      } else in.isNextToken(',')
      if (present) readField(in, "v")(reader.read(in))
      else in.decodeError(s"Object is missing required member '$fieldName'")
    }

    def skipRemaining(): Unit = {
      while (in.isNextToken(',')) in.skip()
      if (!in.isCurrentToken(']')) in.arrayEndOrCommaError()
    }
  }

  /** A row, which is an object of which `f` is the array of its cells. */
  def readRow[T](in: JsonReader)(read: Row => T): T =
    readField(in, "f") {
      if (!in.isNextToken('[')) in.decodeError("expected '['")
      val row = new Row(in)
      val result = read(row)
      row.skipRemaining()
      result
    }
}

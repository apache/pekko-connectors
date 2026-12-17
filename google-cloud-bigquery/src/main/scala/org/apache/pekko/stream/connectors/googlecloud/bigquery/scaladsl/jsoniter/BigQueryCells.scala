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

import com.github.plokhotnyuk.jsoniter_scala.core.{ JsonReader, JsonReaderException }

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

  /**
   * A whole number that is either a JSON number or a JSON string. BigQuery sends it as a string of
   * digits, which is read without a `String` or a `BigDecimal` for it; any other notation of a whole
   * number is read as `readNumber` does.
   */
  def readLong(in: JsonReader, expected: String): Long =
    if (isString(in)) {
      in.setMark()
      try {
        val x = in.readStringAsLong()
        in.resetMark()
        x
      } catch {
        case _: JsonReaderException =>
          in.rollbackToMark()
          toLong(in, readNumber(in, expected), expected)
      }
    } else toLong(in, in.readBigDecimal(null), expected)

  private def toLong(in: JsonReader, number: BigDecimal, expected: String): Long =
    if (number.isValidLong) number.longValue else in.decodeError(s"Expected $expected as number or string")

  /** As `readLong`, for a number that has to be in the range. */
  def readLong(in: JsonReader, expected: String, min: Long, max: Long): Long = {
    val x = readLong(in, expected)
    if (min <= x && x <= max) x else in.decodeError(s"Expected $expected as number or string")
  }

  /** A floating point number that is either a JSON number or a JSON string, read as `readLong` is. */
  def readDouble(in: JsonReader, expected: String): Double =
    if (isString(in)) {
      in.setMark()
      try {
        val x = in.readStringAsDouble()
        in.resetMark()
        x
      } catch {
        case _: JsonReaderException =>
          in.rollbackToMark()
          readNumber(in, expected).doubleValue
      }
    } else in.readDouble()

  /**
   * As `readDouble`, but read as a `Float` from the start: a number that is rounded to a `Double` and then
   * to a `Float` is not always the `Float` that is nearest to it.
   */
  def readFloat(in: JsonReader, expected: String): Float =
    if (isString(in)) {
      in.setMark()
      try {
        val x = in.readStringAsFloat()
        in.resetMark()
        x
      } catch {
        case _: JsonReaderException =>
          in.rollbackToMark()
          readNumber(in, expected).floatValue
      }
    } else in.readFloat()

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
        // the key is compared in the buffer of the reader, without a `String` for it
        if (in.isCharBufEqualsTo(in.readKeyAsCharBuf(), name) && !found) {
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

  /** A row, which is an object of which `f` is the array of its cells. */
  def readRow[T](in: JsonReader)(read: BigQueryProductFormats.Row => T): T =
    readField(in, "f") {
      if (!in.isNextToken('[')) in.decodeError("expected '['")
      val row = new BigQueryProductFormats.Row(in)
      val result = read(row)
      row.skipRemaining()
      result
    }
}

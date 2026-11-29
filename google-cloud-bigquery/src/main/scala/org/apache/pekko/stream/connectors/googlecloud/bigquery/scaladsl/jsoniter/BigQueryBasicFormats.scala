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

import com.github.plokhotnyuk.jsoniter_scala.core.{ JsonReader, JsonWriter }
import org.apache.pekko.util.ByteString

/**
 * Provides the BigQueryJsonFormats for BigQuery table cells of the most important Scala types.
 */
trait BigQueryBasicFormats {
  import BigQueryCells._

  implicit object IntJsonFormat extends BigQueryJsonFormat[Int] {
    def write(x: Int, out: JsonWriter): Unit = out.writeVal(x)
    def read(in: JsonReader): Int = {
      val x = readNumber(in, "Int")
      if (x.isValidInt) x.intValue else in.decodeError("Expected Int as number or string")
    }
  }

  implicit object LongJsonFormat extends BigQueryJsonFormat[Long] {
    def write(x: Long, out: JsonWriter): Unit =
      if (-9007199254740991L <= x & x <= 9007199254740991L)
        out.writeVal(x)
      else
        out.writeVal(x.toString)
    def read(in: JsonReader): Long = {
      val x = readNumber(in, "Long")
      if (x.isValidLong) x.longValue else in.decodeError("Expected Long as number or string")
    }
  }

  implicit object FloatJsonFormat extends BigQueryJsonFormat[Float] {
    def write(x: Float, out: JsonWriter): Unit = out.writeVal(x)
    def read(in: JsonReader): Float = readNumber(in, "Float").floatValue
  }

  implicit object DoubleJsonFormat extends BigQueryJsonFormat[Double] {
    def write(x: Double, out: JsonWriter): Unit = out.writeVal(x)
    def read(in: JsonReader): Double = readNumber(in, "Double").doubleValue
  }

  implicit object ByteJsonFormat extends BigQueryJsonFormat[Byte] {
    def write(x: Byte, out: JsonWriter): Unit = out.writeVal(x)
    def read(in: JsonReader): Byte = {
      val x = readNumber(in, "Byte")
      if (x.isValidByte) x.byteValue else in.decodeError("Expected Byte as number or string")
    }
  }

  implicit object ShortJsonFormat extends BigQueryJsonFormat[Short] {
    def write(x: Short, out: JsonWriter): Unit = out.writeVal(x)
    def read(in: JsonReader): Short = {
      val x = readNumber(in, "Short")
      if (x.isValidShort) x.shortValue else in.decodeError("Expected Short as number or string")
    }
  }

  implicit object BigDecimalJsonFormat extends BigQueryJsonFormat[BigDecimal] {
    def write(x: BigDecimal, out: JsonWriter): Unit = {
      require(x ne null)
      out.writeVal(x.toString)
    }
    def read(in: JsonReader): BigDecimal = readNumber(in, "BigDecimal")
  }

  implicit object BigIntJsonFormat extends BigQueryJsonFormat[BigInt] {
    def write(x: BigInt, out: JsonWriter): Unit = {
      require(x ne null)
      out.writeVal(x.toString)
    }
    def read(in: JsonReader): BigInt = readNumber(in, "BigInt").toBigInt
  }

  implicit object UnitJsonFormat extends BigQueryJsonFormat[Unit] {
    def write(x: Unit, out: JsonWriter): Unit = out.writeVal(1)
    def read(in: JsonReader): Unit = in.skip()
  }

  implicit object BooleanJsonFormat extends BigQueryJsonFormat[Boolean] {
    def write(x: Boolean, out: JsonWriter): Unit = out.writeVal(x)
    def read(in: JsonReader): Boolean =
      if (isString(in)) in.readString(null) match {
        case "true"  => true
        case "false" => false
        case _       => in.decodeError("Expected Boolean as boolean or string")
      }
      else in.readBoolean()
  }

  implicit object CharJsonFormat extends BigQueryJsonFormat[Char] {
    def write(x: Char, out: JsonWriter): Unit = out.writeVal(String.valueOf(x))
    def read(in: JsonReader): Char = {
      val x = readString(in, "Char")
      if (x.length == 1) x.charAt(0) else in.decodeError("Expected Char as single-character string")
    }
  }

  implicit object StringJsonFormat extends BigQueryJsonFormat[String] {
    def write(x: String, out: JsonWriter): Unit = {
      require(x ne null)
      out.writeVal(x)
    }
    def read(in: JsonReader): String = readString(in, "String")
  }

  implicit object SymbolJsonFormat extends BigQueryJsonFormat[Symbol] {
    def write(x: Symbol, out: JsonWriter): Unit = out.writeVal(x.name)
    def read(in: JsonReader): Symbol = Symbol(readString(in, "Symbol"))
  }

  implicit object ByteStringJsonFormat extends BigQueryJsonFormat[ByteString] {
    import java.nio.charset.StandardCharsets.US_ASCII
    def write(x: ByteString, out: JsonWriter): Unit = out.writeVal(x.encodeBase64.decodeString(US_ASCII))
    def read(in: JsonReader): ByteString = {
      val x = readString(in, "ByteString")
      try ByteString(x, US_ASCII).decodeBase64
      catch {
        case _: IllegalArgumentException => in.decodeError("Expected ByteString as Base64 string")
      }
    }
  }
}

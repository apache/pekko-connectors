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

import java.time.{ Instant, LocalDate, LocalDateTime, LocalTime }
import java.time.format.DateTimeFormatter.{ ISO_LOCAL_DATE, ISO_LOCAL_DATE_TIME, ISO_LOCAL_TIME }
import scala.util.control.NonFatal

/**
 * Provides the BigQueryJsonFormats for `java.time` classes.
 */
trait BigQueryJavaTimeFormats {

  private def readAs[T](in: JsonReader, expected: String)(parse: String => T): T = {
    val text = BigQueryCells.readString(in, expected)
    try parse(text)
    catch {
      case NonFatal(_) => in.decodeError(s"Expected $expected as string")
    }
  }

  implicit object bigQueryLocalDateFormat extends BigQueryJsonFormat[LocalDate] {
    override def read(in: JsonReader): LocalDate = readAs(in, "LocalDate")(LocalDate.parse(_, ISO_LOCAL_DATE))
    override def write(date: LocalDate, out: JsonWriter): Unit = out.writeVal(date.format(ISO_LOCAL_DATE))
  }

  implicit object bigQueryLocalTimeFormat extends BigQueryJsonFormat[LocalTime] {
    override def read(in: JsonReader): LocalTime = readAs(in, "LocalTime")(LocalTime.parse(_, ISO_LOCAL_TIME))
    override def write(time: LocalTime, out: JsonWriter): Unit = out.writeVal(time.format(ISO_LOCAL_TIME))
  }

  implicit object bigQueryLocalDateTimeFormat extends BigQueryJsonFormat[LocalDateTime] {
    override def read(in: JsonReader): LocalDateTime =
      readAs(in, "LocalDateTime")(LocalDateTime.parse(_, ISO_LOCAL_DATE_TIME))
    override def write(dateTime: LocalDateTime, out: JsonWriter): Unit =
      out.writeVal(dateTime.format(ISO_LOCAL_DATE_TIME))
  }

  implicit object bigQueryInstantFormat extends BigQueryJsonFormat[Instant] {
    override def read(in: JsonReader): Instant =
      readAs(in, "Instant")(text => Instant.ofEpochMilli((BigDecimal(text) * 1000).toLongExact))
    override def write(instant: Instant, out: JsonWriter): Unit = out.writeVal(instant.toString)
  }
}

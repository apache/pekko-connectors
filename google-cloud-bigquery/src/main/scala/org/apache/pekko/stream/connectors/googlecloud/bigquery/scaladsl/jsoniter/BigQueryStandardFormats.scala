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

/**
 * Provides the BigQueryJsonFormats for the non-collection standard types.
 */
trait BigQueryStandardFormats {

  implicit def bigQueryOptionFormat[T](implicit format: BigQueryJsonFormat[T]): BigQueryJsonFormat[Option[T]] =
    new BigQueryJsonFormat[Option[T]] {
      def write(option: Option[T], out: JsonWriter): Unit = option match {
        case Some(x) => format.write(x, out)
        case None    => out.writeNull()
      }
      def read(in: JsonReader): Option[T] =
        if (BigQueryCells.isNull(in)) None else Some(format.read(in))
    }
}

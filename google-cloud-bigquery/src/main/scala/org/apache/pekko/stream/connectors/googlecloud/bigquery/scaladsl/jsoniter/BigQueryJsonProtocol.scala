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

import com.github.plokhotnyuk.jsoniter_scala.core.{ JsonReader, JsonValueCodec, JsonWriter }

/**
 * Provides all the predefined BigQueryJsonFormats for rows and cells in BigQuery tables.
 */
trait BigQueryJsonProtocol
    extends BigQueryBasicFormats
    with BigQueryStandardFormats
    with BigQueryCollectionFormats
    with BigQueryProductFormats
    with BigQueryJavaTimeFormats {

  /**
   * A jsoniter-scala codec that writes a row as a JSON object, which is how rows are loaded into a table.
   * It cannot read.
   */
  implicit def bigQueryRootJsonWriterCodec[T](implicit writer: BigQueryRootJsonWriter[T]): JsonValueCodec[T] =
    new JsonValueCodec[T] {
      override def decodeValue(in: JsonReader, default: T): T =
        throw new UnsupportedOperationException("a BigQueryRootJsonWriter cannot read")
      override def encodeValue(x: T, out: JsonWriter): Unit = writer.write(x, out)
      override def nullValue: T = null.asInstanceOf[T]
    }
}

object BigQueryJsonProtocol extends BigQueryJsonProtocol

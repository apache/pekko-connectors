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

import scala.annotation.implicitNotFound

/**
 * Reads a cell of a BigQuery table from JSON.
 */
@implicitNotFound(msg = "Cannot find BigQueryJsonReader or BigQueryJsonFormat type class for ${T}")
trait BigQueryJsonReader[T] {
  def read(in: JsonReader): T
}

/**
 * Writes a cell of a BigQuery table as JSON.
 */
@implicitNotFound(msg = "Cannot find BigQueryJsonWriter or BigQueryJsonFormat type class for ${T}")
trait BigQueryJsonWriter[T] {
  def write(x: T, out: JsonWriter): Unit
}

/**
 * Reads and writes cells of BigQuery tables.
 */
trait BigQueryJsonFormat[T] extends BigQueryJsonReader[T] with BigQueryJsonWriter[T]

/**
 * A special BigQueryJsonReader capable of reading a row from a BigQuery table.
 */
@implicitNotFound(msg = "Cannot find BigQueryRootJsonReader or BigQueryRootJsonFormat type class for ${T}")
trait BigQueryRootJsonReader[T] extends BigQueryJsonReader[T]

/**
 * A special BigQueryJsonWriter capable of writing a row to a BigQuery table.
 */
@implicitNotFound(msg = "Cannot find BigQueryRootJsonWriter or BigQueryRootJsonFormat type class for ${T}")
trait BigQueryRootJsonWriter[T] extends BigQueryJsonWriter[T]

/**
 * A special BigQueryJsonFormat signaling that the format produces a row of BigQuery table.
 */
trait BigQueryRootJsonFormat[T]
    extends BigQueryJsonFormat[T]
    with BigQueryRootJsonReader[T]
    with BigQueryRootJsonWriter[T]

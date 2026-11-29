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

import java.lang.reflect.Modifier
import scala.reflect.ClassTag
import scala.reflect.NameTransformer

/**
 * Provides the helpers for constructing custom BigQueryJsonFormat implementations for types implementing the Product trait
 * (especially case classes)
 */
trait BigQueryProductFormats extends BigQueryProductFormatsInstances {

  /** Reads a row, of which the cells are taken in the order of the fields. */
  protected def readRow[T](in: JsonReader)(read: BigQueryProductFormats.Row => T): T =
    BigQueryCells.readRow(in)(row => read(new BigQueryProductFormats.Row(row)))

  /** Writes a product as a JSON object, given the name and the writer of each of its elements. */
  protected def productWriter(fields: (String, BigQueryJsonWriter[?])*): BigQueryProductFormats.ProductWriter =
    new BigQueryProductFormats.ProductWriter(fields)

  /**
   * The names of the fields of a case class, in the order they are declared in.
   */
  protected def extractFieldNames(tag: ClassTag[?]): Array[String] =
    BigQueryProductFormats.extractFieldNames(tag)
}

object BigQueryProductFormats {

  /** The cells of a row that is being read. */
  final class Row private[jsoniter] (row: BigQueryCells.Row) {

    /** The next cell of the row, which is that of the field. */
    def next[T](fieldName: String)(implicit reader: BigQueryJsonReader[T]): T = row.next[T](fieldName)
  }

  /**
   * Writes the elements of a product as the fields of a JSON object, apart from those that are `None`.
   * The fields are written in the alphabetical order of their names.
   */
  final class ProductWriter private[jsoniter] (fields: Seq[(String, BigQueryJsonWriter[?])]) {
    private val sorted: Array[(String, Int, BigQueryJsonWriter[Any])] =
      fields.zipWithIndex
        .map { case ((name, writer), ix) => (name, ix, writer.asInstanceOf[BigQueryJsonWriter[Any]]) }
        .sortBy(_._1)
        .toArray

    def write(p: Product, out: JsonWriter): Unit = {
      out.writeObjectStart()
      sorted.foreach {
        case (name, ix, writer) =>
          val value = p.productElement(ix)
          if (value != None) {
            out.writeKey(name)
            writer.write(value, out)
          }
      }
      out.writeObjectEnd()
    }
  }

  private[bigquery] def extractFieldNames(tag: ClassTag[?]): Array[String] = {
    val clazz = tag.runtimeClass
    try {
      // a case class has a `copy` method with a default for each of its fields
      val fieldCount = clazz.getMethods.count(_.getName.matches("""copy\$default\$\d+"""))
      val fields = clazz.getDeclaredFields.filterNot { field =>
        field.getName.contains("$") || Modifier.isTransient(field.getModifiers) ||
        Modifier.isStatic(field.getModifiers)
      }
      if (fieldCount != fields.length)
        throw new IllegalStateException(
          s"Case class ${clazz.getName} declares additional fields, or its fields cannot be told from its methods")
      fields.map(field => NameTransformer.decode(field.getName))
    } catch {
      case e: IllegalStateException =>
        throw new RuntimeException(s"Cannot determine the field names of ${clazz.getName}", e)
    }
  }
}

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
    BigQueryCells.readRow(in)(read)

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

  /** The cells of a row that is being read, which are taken one after the other. */
  final class Row private[jsoniter] (in: JsonReader) {
    private var first = true

    /** The next cell of the row, which is that of the field. */
    def next[T](fieldName: String)(implicit reader: BigQueryJsonReader[T]): T = {
      val present = if (first) {
        first = false
        if (in.isNextToken(']')) false
        else {
          in.rollbackToken()
          true
        }
      } else in.isNextToken(',')
      if (present) BigQueryCells.readField(in, "v")(reader.read(in))
      else in.decodeError(s"Object is missing required member '$fieldName'")
    }

    private[jsoniter] def skipRemaining(): Unit = {
      while (in.isNextToken(',')) in.skip()
      if (!in.isCurrentToken(']')) in.arrayEndOrCommaError()
    }
  }

  /**
   * Writes the elements of a product as the fields of a JSON object, apart from those that are `None`.
   * The fields are written in the alphabetical order of their names.
   */
  final class ProductWriter private[jsoniter] (fields: Seq[(String, BigQueryJsonWriter[?])]) {
    private val sorted = fields.zipWithIndex.sortBy(_._1._1)
    private val names: Array[String] = sorted.map(_._1._1).toArray
    private val indices: Array[Int] = sorted.map(_._2).toArray
    private val writers: Array[BigQueryJsonWriter[Any]] =
      sorted.map(_._1._2.asInstanceOf[BigQueryJsonWriter[Any]]).toArray

    def write(p: Product, out: JsonWriter): Unit = {
      out.writeObjectStart()
      var i = 0
      while (i < names.length) {
        val value = p.productElement(indices(i))
        if (value != None) {
          out.writeKey(names(i))
          writers(i).write(value, out)
        }
        i += 1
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

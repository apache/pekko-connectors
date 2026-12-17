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

package org.apache.pekko.stream.connectors.googlecloud.bigquery.model

import org.apache.pekko
import pekko.annotation.InternalApi
import com.github.plokhotnyuk.jsoniter_scala.core.{ JsonReader, JsonValueCodec, JsonWriter }

import scala.reflect.ClassTag

@InternalApi
private[model] abstract class StringEnum {
  def value: String
  final def getValue: String = value
}

@InternalApi
private[model] object StringEnum {
  def jsonFormat[T <: StringEnum](f: String => T)(implicit ct: ClassTag[T]): JsonValueCodec[T] =
    new JsonValueCodec[T] {
      override def encodeValue(obj: T, out: JsonWriter): Unit = out.writeVal(obj.value)
      override def decodeValue(in: JsonReader, default: T): T =
        if (in.isNextToken('"')) {
          in.rollbackToken()
          f(in.readString(null))
        } else in.decodeError(s"Expected ${ct.runtimeClass.getSimpleName} as string")
      override def nullValue: T = null.asInstanceOf[T]
    }
}

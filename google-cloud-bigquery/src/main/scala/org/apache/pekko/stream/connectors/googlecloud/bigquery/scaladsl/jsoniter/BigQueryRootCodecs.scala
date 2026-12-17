/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements. See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.apache.pekko.stream.connectors.googlecloud.bigquery.scaladsl.jsoniter

import com.github.plokhotnyuk.jsoniter_scala.core.{ JsonReader, JsonValueCodec, JsonWriter }
import org.apache.pekko.annotation.InternalApi

/**
 * INTERNAL API
 *
 * The jsoniter-scala codecs for the rows of a BigQuery table, which are read and written differently.
 */
@InternalApi
private[bigquery] object BigQueryRootCodecs {

  def reading[T](reader: BigQueryRootJsonReader[T]): JsonValueCodec[T] = new JsonValueCodec[T] {
    override def decodeValue(in: JsonReader, default: T): T = reader.read(in)
    override def encodeValue(x: T, out: JsonWriter): Unit =
      throw new UnsupportedOperationException("a BigQueryRootJsonReader cannot write")
    override def nullValue: T = null.asInstanceOf[T]
  }

  def writing[T](writer: BigQueryRootJsonWriter[T]): JsonValueCodec[T] = new JsonValueCodec[T] {
    override def decodeValue(in: JsonReader, default: T): T =
      throw new UnsupportedOperationException("a BigQueryRootJsonWriter cannot read")
    override def encodeValue(x: T, out: JsonWriter): Unit = writer.write(x, out)
    override def nullValue: T = null.asInstanceOf[T]
  }
}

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

package org.apache.pekko.stream.connectors.googlecloud.bigquery.model

import com.github.plokhotnyuk.jsoniter_scala.core.{ JsonReader, JsonValueCodec, JsonWriter }
import org.apache.pekko.annotation.InternalApi

import scala.concurrent.duration.{ DurationLong, FiniteDuration }

/**
 * INTERNAL API
 *
 * The codecs for the BigQuery REST API's representation of the types that it does not write as JSON does.
 */
@InternalApi
private[bigquery] object RestJsonCodecs {

  /** A number, which BigQuery sends as a string when it is an `int64`. */
  private def readLong(in: JsonReader): Long = {
    val token = in.nextToken()
    in.rollbackToken()
    if (token == '"') {
      val text = in.readString(null)
      try text.toLong
      catch {
        case _: NumberFormatException => in.decodeError("Expected Long as number or string")
      }
    } else in.readLong()
  }

  implicit val longCodec: JsonValueCodec[Long] = new JsonValueCodec[Long] {
    override def decodeValue(in: JsonReader, default: Long): Long = readLong(in)
    override def encodeValue(x: Long, out: JsonWriter): Unit = out.writeVal(x)
    override def nullValue: Long = 0L
  }

  /** A duration is a number of milliseconds. */
  implicit val finiteDurationCodec: JsonValueCodec[FiniteDuration] = new JsonValueCodec[FiniteDuration] {
    override def decodeValue(in: JsonReader, default: FiniteDuration): FiniteDuration = readLong(in).millis
    override def encodeValue(x: FiniteDuration, out: JsonWriter): Unit = out.writeVal(x.toMillis)
    override def nullValue: FiniteDuration = null
  }
}

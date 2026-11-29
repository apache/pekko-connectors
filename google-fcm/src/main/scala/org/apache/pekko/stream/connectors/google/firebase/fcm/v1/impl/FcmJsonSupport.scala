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

package org.apache.pekko.stream.connectors.google.firebase.fcm.v1.impl

import java.nio.charset.StandardCharsets

import com.github.pjfanning.pekkohttpjsoniterscala.JsoniterScalaSupport
import com.github.plokhotnyuk.jsoniter_scala.core.{ readFromArray, JsonReader, JsonValueCodec, JsonWriter }
import com.github.plokhotnyuk.jsoniter_scala.macros.{ CodecMakerConfig, JsonCodecMaker }
import org.apache.pekko
import pekko.annotation.InternalApi
import pekko.stream.connectors.google.firebase.fcm.v1.models._

/**
 * INTERNAL API
 */
@InternalApi
private[fcm] case class FcmSend(validate_only: Boolean, message: FcmNotification)

/**
 * INTERNAL API
 */
@InternalApi
private[fcm] object FcmJsonSupport extends JsoniterScalaSupport {

  /** JSON that is kept as the text it was given as, rather than as a value of the model. */
  private final case class RawJson(json: String)

  private val skippingCodec: JsonValueCodec[Unit] = new JsonValueCodec[Unit] {
    override def decodeValue(in: JsonReader, default: Unit): Unit = in.skip()
    override def encodeValue(x: Unit, out: JsonWriter): Unit = out.writeNull()
    override def nullValue: Unit = ()
  }

  private implicit val rawJsonFormat: JsonValueCodec[RawJson] = new JsonValueCodec[RawJson] {
    override def decodeValue(in: JsonReader, default: RawJson): RawJson = RawJson(compact(in.readRawValAsBytes()))
    override def encodeValue(x: RawJson, out: JsonWriter): Unit = {
      val bytes = x.json.getBytes(StandardCharsets.UTF_8)
      // fails unless the text is JSON, so that it cannot break the JSON that it is written into
      readFromArray(bytes)(skippingCodec)
      out.writeRawVal(bytes)
    }
    override def nullValue: RawJson = null
  }

  /** The JSON without the whitespace between its tokens. */
  private def compact(json: Array[Byte]): String = {
    val out = new java.io.ByteArrayOutputStream(json.length)
    var inString = false
    var escaped = false
    var i = 0
    while (i < json.length) {
      val b = json(i)
      if (inString) {
        out.write(b.toInt)
        if (escaped) escaped = false
        else if (b == '\\') escaped = true
        else if (b == '"') inString = false
      } else if (b == '"') {
        inString = true
        out.write(b.toInt)
      } else if (b != ' ' && b != '\n' && b != '\r' && b != '\t') out.write(b.toInt)
      i += 1
    }
    new String(out.toByteArray, StandardCharsets.UTF_8)
  }

  /** A codec for a type that is written as the fields of a `J`. */
  private def mapped[A <: AnyRef, J](codec: JsonValueCodec[J])(read: J => A, write: A => J): JsonValueCodec[A] =
    new JsonValueCodec[A] {
      override def decodeValue(in: JsonReader, default: A): A = {
        val json = codec.decodeValue(in, codec.nullValue)
        if (json == null) in.decodeError("expected a JSON object") else read(json)
      }
      override def encodeValue(x: A, out: JsonWriter): Unit = codec.encodeValue(write(x), out)
      override def nullValue: A = null.asInstanceOf[A]
    }

  private def enumFormat[A <: AnyRef](name: String, values: (String, A)*): JsonValueCodec[A] =
    new JsonValueCodec[A] {
      override def decodeValue(in: JsonReader, default: A): A = {
        val value = in.readString(null)
        values.collectFirst { case (`value`, a) => a }.getOrElse(in.decodeError(s"$name expected, but we get $value"))
      }
      override def encodeValue(x: A, out: JsonWriter): Unit =
        out.writeVal(values.collectFirst { case (value, `x`) => value }.get)
      override def nullValue: A = null.asInstanceOf[A]
    }

  implicit val FcmSuccessResponseJsonFormat: JsonValueCodec[FcmSuccessResponse] = JsonCodecMaker.make

  /** The whole of the response is kept as the error. */
  implicit val FcmErrorResponseJsonFormat: JsonValueCodec[FcmErrorResponse] = new JsonValueCodec[FcmErrorResponse] {
    override def decodeValue(in: JsonReader, default: FcmErrorResponse): FcmErrorResponse =
      FcmErrorResponse(compact(in.readRawValAsBytes()))
    override def encodeValue(x: FcmErrorResponse, out: JsonWriter): Unit =
      rawJsonFormat.encodeValue(RawJson(x.rawError), out)
    override def nullValue: FcmErrorResponse = null
  }

  implicit val fcmOptionsJsonFormat: JsonValueCodec[FcmOptions] = JsonCodecMaker.make
  implicit val apnsFcmOptionsJsonFormat: JsonValueCodec[ApnsFcmOptions] = JsonCodecMaker.make
  implicit val webPushFcmOptionsJsonFormat: JsonValueCodec[WebPushFcmOptions] = JsonCodecMaker.make

  private final case class FcmOptionJson(analytics_label: Option[String], image: Option[String], link: Option[String])
  private val fcmOptionJsonFormat: JsonValueCodec[FcmOptionJson] = JsonCodecMaker.make

  /** The kinds of options have no field that tells them apart, other than the ones that only one of them has. */
  implicit val FcmOptionsFormat: JsonValueCodec[FcmOption] = new JsonValueCodec[FcmOption] {
    override def decodeValue(in: JsonReader, default: FcmOption): FcmOption = {
      val json = fcmOptionJsonFormat.decodeValue(in, fcmOptionJsonFormat.nullValue)
      if (json == null) in.decodeError("expected a JSON object")
      else if (json.image.isDefined) ApnsFcmOptions(json.analytics_label, json.image)
      else if (json.link.isDefined) WebPushFcmOptions(json.analytics_label, json.link)
      else FcmOptions(json.analytics_label.getOrElse(in.decodeError("missing required field \"analytics_label\"")))
    }
    override def encodeValue(x: FcmOption, out: JsonWriter): Unit = x match {
      case apns: ApnsFcmOptions       => apnsFcmOptionsJsonFormat.encodeValue(apns, out)
      case webPush: WebPushFcmOptions => webPushFcmOptionsJsonFormat.encodeValue(webPush, out)
      case main: FcmOptions           => fcmOptionsJsonFormat.encodeValue(main, out)
    }
    override def nullValue: FcmOption = null
  }

  // the payload of an APNs message is JSON that is given as text
  private final case class ApnsConfigJson(
      headers: Option[Map[String, String]],
      payload: Option[RawJson],
      fcm_options: Option[FcmOption])
  private val apnsConfigJsonFormat: JsonValueCodec[ApnsConfigJson] =
    JsonCodecMaker.make(CodecMakerConfig.withTransientEmpty(false))

  implicit val ApnsConfigJsonFormat: JsonValueCodec[ApnsConfig] =
    mapped(apnsConfigJsonFormat)(
      json => ApnsConfig(json.headers, json.payload.map(_.json), json.fcm_options),
      config => ApnsConfigJson(config.headers, config.payload.map(RawJson.apply), config.fcm_options))

  // the notification of a web push message is JSON that is given as text
  private final case class WebPushConfigJson(
      headers: Option[Map[String, String]],
      data: Option[Map[String, String]],
      notification: Option[RawJson],
      fcm_options: Option[FcmOption])
  private val webPushConfigJsonFormat: JsonValueCodec[WebPushConfigJson] =
    JsonCodecMaker.make(CodecMakerConfig.withTransientEmpty(false))

  implicit val WebPushConfigJsonFormat: JsonValueCodec[WebPushConfig] =
    mapped(webPushConfigJsonFormat)(
      json => WebPushConfig(json.headers, json.data, json.notification.map(_.json), json.fcm_options),
      config =>
        WebPushConfigJson(config.headers, config.data, config.notification.map(RawJson.apply), config.fcm_options))

  implicit val AndroidMessagePriorityFormat: JsonValueCodec[AndroidMessagePriority] =
    enumFormat[AndroidMessagePriority]("AndroidMessagePriority", "NORMAL" -> Normal, "HIGH" -> High)

  implicit val NotificationPriorityFormat: JsonValueCodec[NotificationPriority] =
    enumFormat[NotificationPriority](
      "NotificationPriority",
      "PRIORITY_MIN" -> PriorityMin,
      "PRIORITY_LOW" -> PriorityLow,
      "PRIORITY_DEFAULT" -> PriorityDefault,
      "PRIORITY_HIGH" -> PriorityHigh,
      "PRIORITY_MAX" -> PriorityMax)

  implicit val VisibilityFormat: JsonValueCodec[Visibility] =
    enumFormat[Visibility]("Visibility", "PRIVATE" -> Private, "PUBLIC" -> Public, "SECRET" -> Secret)

  // Derived for the whole message, with the codecs above for the types that are not written as they are
  // declared. A field that is `None` is left out, and a collection is written even when it is empty.
  implicit val fcmSendJsonFormat: JsonValueCodec[FcmSend] =
    JsonCodecMaker.make(CodecMakerConfig.withTransientEmpty(false))
}

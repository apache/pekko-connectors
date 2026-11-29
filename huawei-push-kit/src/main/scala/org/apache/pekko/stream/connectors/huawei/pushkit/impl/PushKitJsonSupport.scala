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

package org.apache.pekko.stream.connectors.huawei.pushkit.impl

import java.nio.charset.StandardCharsets

import com.github.pjfanning.pekkohttpjsoniterscala.JsoniterScalaSupport
import com.github.plokhotnyuk.jsoniter_scala.core.{ readFromArray, JsonReader, JsonValueCodec, JsonWriter }
import com.github.plokhotnyuk.jsoniter_scala.macros.{ CodecMakerConfig, JsonCodecMaker }
import org.apache.pekko
import pekko.annotation.InternalApi
import pekko.http.scaladsl.unmarshalling.FromEntityUnmarshaller
import pekko.stream.connectors.huawei.pushkit.models.{ ErrorResponse, PushKitResponse }
import pekko.stream.connectors.huawei.pushkit.models._
import pekko.stream.connectors.huawei.pushkit.impl.HmsTokenApi.OAuthResponse

/**
 * INTERNAL API
 */
@InternalApi
private[pushkit] case class PushKitSend(validate_only: Boolean, message: PushKitNotification)

/**
 * INTERNAL API
 */
@InternalApi
private[pushkit] object PushKitJsonSupport extends JsoniterScalaSupport {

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

  private val oAuthResponseJsonFormat: JsonValueCodec[OAuthResponse] = JsonCodecMaker.make

  /**
   * By default a jsoniter-scala parse error quotes the bytes around the failure, and here those are an
   * access token, so they are not appended to the error.
   */
  implicit val oAuthResponseUnmarshaller: FromEntityUnmarshaller[OAuthResponse] =
    unmarshaller(
      oAuthResponseJsonFormat,
      JsoniterScalaSupport.defaultReaderConfig.withAppendHexDumpToParseException(false))

  private final case class PushKitResponseJson(code: String, msg: String, requestId: Option[String])
  private val pushKitResponseJsonFormat: JsonValueCodec[PushKitResponseJson] = JsonCodecMaker.make

  implicit val HmsResponseJsonFormat: JsonValueCodec[PushKitResponse] =
    mapped(pushKitResponseJsonFormat)(
      json => PushKitResponse(json.code, json.msg, json.requestId.orNull),
      response => PushKitResponseJson(response.code, response.msg, Option(response.requestId)))

  /** The whole of the response is kept as the error. */
  implicit val ErrorResponseJsonFormat: JsonValueCodec[ErrorResponse] = new JsonValueCodec[ErrorResponse] {
    override def decodeValue(in: JsonReader, default: ErrorResponse): ErrorResponse =
      ErrorResponse(compact(in.readRawValAsBytes()))
    override def encodeValue(x: ErrorResponse, out: JsonWriter): Unit =
      rawJsonFormat.encodeValue(RawJson(x.rawError), out)
    override def nullValue: ErrorResponse = null
  }

  // android -> huawei push kit
  // `multi_lang_key` is JSON that is given as text
  private final case class AndroidNotificationJson(
      title: Option[String],
      body: Option[String],
      icon: Option[String],
      color: Option[String],
      sound: Option[String],
      default_sound: Option[Boolean],
      tag: Option[String],
      click_action: Option[ClickAction],
      body_loc_key: Option[String],
      body_loc_args: Option[Seq[String]],
      title_loc_key: Option[String],
      title_loc_args: Option[Seq[String]],
      multi_lang_key: Option[RawJson],
      channel_id: Option[String],
      notify_summary: Option[String],
      image: Option[String],
      style: Option[Int],
      big_title: Option[String],
      big_body: Option[String],
      auto_clear: Option[Int],
      notify_id: Option[Int],
      group: Option[String],
      badge: Option[BadgeNotification],
      ticker: Option[String],
      when: Option[String],
      importance: Option[String],
      use_default_vibrate: Option[Boolean],
      use_default_light: Option[Boolean],
      vibrate_config: Option[Seq[String]],
      visibility: Option[String],
      light_settings: Option[LightSettings],
      foreground_show: Option[Boolean],
      profile_id: Option[String],
      inbox_content: Option[Seq[String]],
      buttons: Option[Seq[Button]])
  private val androidNotificationJsonFormat: JsonValueCodec[AndroidNotificationJson] =
    JsonCodecMaker.make(CodecMakerConfig.withTransientEmpty(false))

  implicit val AndroidNotificationJsonFormat: JsonValueCodec[AndroidNotification] =
    mapped(androidNotificationJsonFormat)(
      json =>
        AndroidNotification(
          title = json.title,
          body = json.body,
          icon = json.icon,
          color = json.color,
          sound = json.sound,
          default_sound = json.default_sound,
          tag = json.tag,
          click_action = json.click_action,
          body_loc_key = json.body_loc_key,
          body_loc_args = json.body_loc_args,
          title_loc_key = json.title_loc_key,
          title_loc_args = json.title_loc_args,
          multi_lang_key = json.multi_lang_key.map(_.json),
          channel_id = json.channel_id,
          notify_summary = json.notify_summary,
          image = json.image,
          style = json.style,
          big_title = json.big_title,
          big_body = json.big_body,
          auto_clear = json.auto_clear,
          notify_id = json.notify_id,
          group = json.group,
          badge = json.badge,
          ticker = json.ticker,
          when = json.when,
          importance = json.importance,
          use_default_vibrate = json.use_default_vibrate,
          use_default_light = json.use_default_light,
          vibrate_config = json.vibrate_config,
          visibility = json.visibility,
          light_settings = json.light_settings,
          foreground_show = json.foreground_show,
          profile_id = json.profile_id,
          inbox_content = json.inbox_content,
          buttons = json.buttons),
      notification =>
        AndroidNotificationJson(
          title = notification.title,
          body = notification.body,
          icon = notification.icon,
          color = notification.color,
          sound = notification.sound,
          default_sound = notification.default_sound,
          tag = notification.tag,
          click_action = notification.click_action,
          body_loc_key = notification.body_loc_key,
          body_loc_args = notification.body_loc_args,
          title_loc_key = notification.title_loc_key,
          title_loc_args = notification.title_loc_args,
          multi_lang_key = notification.multi_lang_key.map(RawJson.apply),
          channel_id = notification.channel_id,
          notify_summary = notification.notify_summary,
          image = notification.image,
          style = notification.style,
          big_title = notification.big_title,
          big_body = notification.big_body,
          auto_clear = notification.auto_clear,
          notify_id = notification.notify_id,
          group = notification.group,
          badge = notification.badge,
          ticker = notification.ticker,
          when = notification.when,
          importance = notification.importance,
          use_default_vibrate = notification.use_default_vibrate,
          use_default_light = notification.use_default_light,
          vibrate_config = notification.vibrate_config,
          visibility = notification.visibility,
          light_settings = notification.light_settings,
          foreground_show = notification.foreground_show,
          profile_id = notification.profile_id,
          inbox_content = notification.inbox_content,
          buttons = notification.buttons))

  // apns -> huawei push kit
  // all of its fields are JSON that is given as text
  private final case class ApnsConfigJson(
      hms_options: Option[RawJson],
      headers: Option[RawJson],
      payload: Option[RawJson])
  private val apnsConfigJsonFormat: JsonValueCodec[ApnsConfigJson] = JsonCodecMaker.make

  implicit val ApnsConfigResponseJsonFormat: JsonValueCodec[ApnsConfig] =
    mapped(apnsConfigJsonFormat)(
      json => ApnsConfig(json.hms_options.map(_.json), json.headers.map(_.json), json.payload.map(_.json)),
      config =>
        ApnsConfigJson(
          config.hms_options.map(RawJson.apply),
          config.headers.map(RawJson.apply),
          config.payload.map(RawJson.apply)))

  // web -> huawei push kit
  // `hms_options` is JSON that is given as text
  private final case class WebConfigJson(
      hms_options: Option[RawJson],
      headers: Option[Map[String, String]],
      notification: Option[WebNotification])
  private val webConfigJsonFormat: JsonValueCodec[WebConfigJson] =
    JsonCodecMaker.make(CodecMakerConfig.withTransientEmpty(false))

  implicit val WebPushConfigJsonFormat: JsonValueCodec[WebConfig] =
    mapped(webConfigJsonFormat)(
      json => WebConfig(json.hms_options.map(_.json), json.headers, json.notification),
      config => WebConfigJson(config.hms_options.map(RawJson.apply), config.headers, config.notification))

  // app -> huawei push kit
  // Derived for the whole message, with the codecs above for the types that are not written as they are
  // declared. A field that is `None` is left out, and a collection is written even when it is empty.
  implicit val pushKitSendJsonFormat: JsonValueCodec[PushKitSend] =
    JsonCodecMaker.make(CodecMakerConfig.withTransientEmpty(false))
}

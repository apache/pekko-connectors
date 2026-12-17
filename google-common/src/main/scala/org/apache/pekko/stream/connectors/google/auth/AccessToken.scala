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

package org.apache.pekko.stream.connectors.google.auth

import org.apache.pekko
import pekko.annotation.InternalApi
import pekko.http.scaladsl.unmarshalling.{ FromEntityUnmarshaller, Unmarshaller }
import com.github.pjfanning.pekkohttpjsoniterscala.JsoniterScalaSupport
import com.github.plokhotnyuk.jsoniter_scala.core.{ JsonValueCodec, ReaderConfig }
import com.github.plokhotnyuk.jsoniter_scala.macros.JsonCodecMaker
import pdi.jwt.JwtTime

import java.time.Clock
import scala.concurrent.duration._

@InternalApi
private[auth] final case class AccessToken(token: String, expiresAt: Long) {
  def expiresSoon(in: FiniteDuration = 1.minute)(implicit clock: Clock): Boolean =
    expiresAt < JwtTime.nowSeconds + in.toSeconds

  override def toString: String =
    "AccessToken(token=*****," +
    s"expiresAt=$expiresAt)"
}

@InternalApi
private[auth] object AccessToken {
  implicit def unmarshaller[T](implicit unmarshaller: Unmarshaller[T, AccessTokenResponse],
      clock: Clock): Unmarshaller[T, AccessToken] =
    unmarshaller.map {
      case AccessTokenResponse(access_token, _, expires_in) =>
        AccessToken(access_token, JwtTime.nowSeconds + expires_in)
    }
}

@InternalApi
private[auth] final case class AccessTokenResponse(access_token: String, token_type: String, expires_in: Int) {
  override def toString: String =
    "AccessTokenResponse(access_token=*****," +
    s"token_type=$token_type," +
    s"expires_in=$expires_in)"
}

@InternalApi
private[auth] object AccessTokenResponse {
  implicit val format: JsonValueCodec[AccessTokenResponse] = JsonCodecMaker.make

  /**
   * By default a jsoniter-scala parse error quotes the bytes around the failure, and here those are
   * tokens and private keys, so the readers of credentials must not append them to the error.
   */
  val readerConfig: ReaderConfig =
    JsoniterScalaSupport.defaultReaderConfig.withAppendHexDumpToParseException(false)

  implicit val entityUnmarshaller: FromEntityUnmarshaller[AccessTokenResponse] =
    JsoniterScalaSupport.unmarshaller(format, readerConfig)
}

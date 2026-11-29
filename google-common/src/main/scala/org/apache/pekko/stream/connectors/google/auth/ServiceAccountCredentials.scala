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

import com.github.plokhotnyuk.jsoniter_scala.core.{ readFromString, JsonValueCodec }
import com.github.plokhotnyuk.jsoniter_scala.macros.JsonCodecMaker
import org.apache.pekko
import pekko.actor.ClassicActorSystemProvider
import pekko.annotation.InternalApi
import pekko.stream.Materializer
import pekko.stream.connectors.google.RequestSettings
import com.typesafe.config.Config

import java.time.Clock
import scala.concurrent.Future
import scala.io.Source

@InternalApi
private[connectors] object ServiceAccountCredentials {

  def apply(projectId: String, clientEmail: String, privateKey: String, scopes: Set[String])(
      implicit system: ClassicActorSystemProvider): Credentials =
    new ServiceAccountCredentials(projectId, clientEmail, privateKey, scopes)

  def apply(c: Config, scopes: Set[String])(implicit system: ClassicActorSystemProvider): Credentials = {
    val (projectId, clientEmail, privateKey) = {
      if (c.getString("private-key").nonEmpty) {
        (
          c.getString("project-id"),
          c.getString("client-email"),
          c.getString("private-key"))
      } else {
        val src = Source.fromFile(c.getString("path"))
        val credentials =
          try readFromString[ServiceAccountCredentialsFile](src.mkString, AccessTokenResponse.readerConfig)
          finally src.close()
        (credentials.project_id, credentials.client_email, credentials.private_key)
      }
    }
    require(
      projectId.nonEmpty && clientEmail.nonEmpty && privateKey.nonEmpty && scopes.nonEmpty && scopes.forall(_.nonEmpty),
      "Service account requires that project-id, client-email, private-key, and at least one scope are specified.")
    apply(projectId, clientEmail, privateKey, scopes)
  }

  final case class ServiceAccountCredentialsFile(project_id: String, client_email: String, private_key: String) {
    override def toString: String =
      "ServiceAccountCredentialsFile(" +
      s"project_id=$project_id," +
      s"client_email=$client_email," +
      s"private_key=*****)"
  }
  implicit val serviceAccountCredentialsFormat: JsonValueCodec[ServiceAccountCredentialsFile] = JsonCodecMaker.make
}

@InternalApi
private final class ServiceAccountCredentials(projectId: String,
    clientEmail: String,
    privateKey: String,
    scopes: Set[String])(implicit mat: Materializer)
    extends OAuth2Credentials(projectId) {

  override protected def getAccessToken()(implicit mat: Materializer,
      settings: RequestSettings,
      clock: Clock): Future[AccessToken] = {
    GoogleOAuth2.getAccessToken(clientEmail, privateKey, scopes)
  }
}

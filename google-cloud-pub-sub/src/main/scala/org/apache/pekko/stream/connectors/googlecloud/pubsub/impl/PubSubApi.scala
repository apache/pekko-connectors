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

package org.apache.pekko.stream.connectors.googlecloud.pubsub.impl

import com.github.pjfanning.pekkohttpjsoniterscala.JsoniterScalaSupport._
import com.github.plokhotnyuk.jsoniter_scala.core.{ JsonReader, JsonValueCodec, JsonWriter }
import com.github.plokhotnyuk.jsoniter_scala.macros.{ CodecMakerConfig, JsonCodecMaker }
import org.apache.pekko
import pekko.actor.ActorSystem
import pekko.annotation.InternalApi
import pekko.http.scaladsl.Http.HostConnectionPool
import pekko.http.scaladsl.marshalling.Marshal
import pekko.http.scaladsl.model.HttpMethods.POST
import pekko.http.scaladsl.model._
import pekko.http.scaladsl.unmarshalling.{ FromResponseUnmarshaller, Unmarshal, Unmarshaller }
import pekko.stream.connectors.google.{ GoogleAttributes, GoogleSettings, RequestSettings }
import pekko.stream.connectors.google.http.GoogleHttp
import pekko.stream.connectors.google.implicits._
import pekko.stream.connectors.googlecloud.pubsub._
import pekko.stream.scaladsl.{ Flow, FlowWithContext }
import pekko.{ Done, NotUsed }

import java.time.Instant
import scala.collection.immutable
import scala.concurrent.{ ExecutionContext, Future }
import scala.util.Try

/**
 * https://cloud.google.com/pubsub/docs/reference/rest/
 */
@InternalApi
private[pubsub] object PubSubApi extends PubSubApi {
  val DefaultPubSubGoogleApisHost = "pubsub.googleapis.com"
  val DefaultPubSubGoogleApisPort = 443
  val PubSubEmulatorHostVarName = "PUBSUB_EMULATOR_HOST"
  val PubSubEmulatorPortVarName = "PUBSUB_EMULATOR_PORT"

  val PubSubGoogleApisHost: String = PubSubEmulatorHost.getOrElse(DefaultPubSubGoogleApisHost)
  val PubSubGoogleApisPort: Int = PubSubEmulatorPort.getOrElse(DefaultPubSubGoogleApisPort)

  override def isEmulated = PubSubEmulatorHost.nonEmpty

  private[pubsub] lazy val PubSubEmulatorHost: Option[String] = sys.props
    .get(PubSubEmulatorHostVarName)
    .orElse(sys.env.get(PubSubEmulatorHostVarName))

  private[pubsub] lazy val PubSubEmulatorPort: Option[Int] = sys.props
    .get(PubSubEmulatorPortVarName)
    .orElse(sys.env.get(PubSubEmulatorPortVarName))
    .map(port => Int.unbox(Integer.valueOf(port)))

}

/**
 * The JSON of the Pub/Sub REST API. The model classes are not case classes, so the codecs are derived
 * for case classes that mirror the JSON and are then mapped to the model.
 */
@InternalApi
private[impl] object PubSubApiJson {

  private final case class PublishMessageJson(
      data: String,
      orderingKey: Option[String],
      attributes: Option[immutable.Map[String, String]])

  private final case class PublishRequestJson(messages: Seq[PublishMessageJson])

  private final case class PublishResponseJson(messageIds: Seq[String])

  private final case class PubSubMessageJson(
      messageId: String,
      publishTime: Instant,
      data: Option[String],
      orderingKey: Option[String],
      attributes: Option[immutable.Map[String, String]])

  private final case class ReceivedMessageJson(ackId: String, message: PubSubMessageJson)

  private final case class PullResponseJson(receivedMessages: Option[Seq[ReceivedMessageJson]])

  private final case class AcknowledgeRequestJson(ackIds: Seq[String])

  // A collection is written even when it is empty and has to be there to be read, as it was before.

  private val publishRequestJsonCodec: JsonValueCodec[PublishRequestJson] = JsonCodecMaker.make(
    CodecMakerConfig.withTransientEmpty(false).withRequireCollectionFields(true))

  private val publishResponseJsonCodec: JsonValueCodec[PublishResponseJson] = JsonCodecMaker.make(
    CodecMakerConfig.withTransientEmpty(false).withRequireCollectionFields(true))

  private val pullResponseJsonCodec: JsonValueCodec[PullResponseJson] = JsonCodecMaker.make(
    CodecMakerConfig.withTransientEmpty(false).withRequireCollectionFields(true))

  private val acknowledgeRequestJsonCodec: JsonValueCodec[AcknowledgeRequestJson] = JsonCodecMaker.make(
    CodecMakerConfig.withTransientEmpty(false).withRequireCollectionFields(true))

  val pullRequestCodec: JsonValueCodec[PullRequest] = JsonCodecMaker.make

  val publishRequestCodec: JsonValueCodec[PublishRequest] =
    mapped(publishRequestJsonCodec)(
      json => PublishRequest(json.messages.map(m => PublishMessage(m.data, m.attributes, m.orderingKey))),
      request =>
        PublishRequestJson(request.messages.map(m => PublishMessageJson(m.data, m.orderingKey, m.attributes))))

  val publishResponseCodec: JsonValueCodec[PublishResponse] =
    mapped(publishResponseJsonCodec)(
      json => PublishResponse(json.messageIds),
      response => PublishResponseJson(response.messageIds))

  val pullResponseCodec: JsonValueCodec[PullResponse] =
    mapped(pullResponseJsonCodec)(
      json =>
        PullResponse(json.receivedMessages.map(_.map { received =>
          val m = received.message
          ReceivedMessage(received.ackId,
            PubSubMessage(m.data, m.attributes, m.messageId, m.publishTime, m.orderingKey))
        })),
      response =>
        PullResponseJson(response.receivedMessages.map(_.map { received =>
          val m = received.message
          ReceivedMessageJson(received.ackId,
            PubSubMessageJson(m.messageId, m.publishTime, m.data, m.orderingKey, m.attributes))
        })))

  val acknowledgeRequestCodec: JsonValueCodec[AcknowledgeRequest] =
    mapped(acknowledgeRequestJsonCodec)(
      json => AcknowledgeRequest(json.ackIds: _*),
      request => AcknowledgeRequestJson(request.ackIds))

  private def mapped[A <: AnyRef, J](codec: JsonValueCodec[J])(read: J => A, write: A => J): JsonValueCodec[A] =
    new JsonValueCodec[A] {
      override def decodeValue(in: JsonReader, default: A): A = {
        val json = codec.decodeValue(in, codec.nullValue)
        if (json == null) in.decodeError("expected a JSON object") else read(json)
      }
      override def encodeValue(x: A, out: JsonWriter): Unit = codec.encodeValue(write(x), out)
      override def nullValue: A = null.asInstanceOf[A]
    }
}

@InternalApi
private[pubsub] trait PubSubApi {
  def PubSubGoogleApisHost: String
  def PubSubGoogleApisPort: Int
  def isEmulated: Boolean

  import PubSubApiJson._

  private implicit val pullRequestFormat: JsonValueCodec[PullRequest] = pullRequestCodec
  private implicit val pullResponseFormat: JsonValueCodec[PullResponse] = pullResponseCodec
  private implicit val acknowledgeRequestFormat: JsonValueCodec[AcknowledgeRequest] = acknowledgeRequestCodec
  private implicit val publishRequestFormat: JsonValueCodec[PublishRequest] = publishRequestCodec
  private implicit val publishResponseFormat: JsonValueCodec[PublishResponse] = publishResponseCodec

  private def scheme: String = if (isEmulated) "http" else "https"

  def pull(subscription: String, returnImmediately: Boolean, maxMessages: Int): Flow[Done, PullResponse, NotUsed] =
    Flow
      .fromMaterializer { (mat, attr) =>
        import mat.executionContext
        implicit val settings: GoogleSettings = GoogleAttributes.resolveSettings(mat, attr)
        implicit val requestSettings: RequestSettings = settings.requestSettings

        val url: Uri = Uri.from(
          scheme = scheme,
          host = PubSubGoogleApisHost,
          port = PubSubGoogleApisPort,
          path = s"/v1/projects/${settings.projectId}/subscriptions/$subscription:pull")

        Flow[Done].mapAsync(1) { _ =>
          for {
            entity <- Marshal(PullRequest(returnImmediately, maxMessages)).to[RequestEntity]
            request = HttpRequest(POST, url, entity = entity)
            response <- if (isEmulated)
              GoogleHttp(mat.system).singleRequest[PullResponse](request)
            else
              GoogleHttp(mat.system).singleAuthenticatedRequest[PullResponse](request)
          } yield response
        }
      }
      .mapMaterializedValue(_ => NotUsed)

  private implicit val pullResponseUnmarshaller: FromResponseUnmarshaller[PullResponse] =
    Unmarshaller.withMaterializer { implicit ec => implicit mat => (response: HttpResponse) =>
      response.status match {
        case StatusCodes.Success(_) if response.entity.contentType == ContentTypes.`application/json` =>
          Unmarshal(response.entity).to[PullResponse]
        case status =>
          Unmarshal(response.entity).to[String].map { entity =>
            throw new RuntimeException(s"Unexpected pull response. Code: [$status]. Entity: [$entity]")
          }
      }
    }.withDefaultRetry

  def acknowledge(subscription: String): Flow[AcknowledgeRequest, Done, NotUsed] =
    Flow
      .fromMaterializer { (mat, attr) =>
        import mat.executionContext
        implicit val settings: GoogleSettings = GoogleAttributes.resolveSettings(mat, attr)
        implicit val requestSettings: RequestSettings = settings.requestSettings

        val url: Uri = Uri.from(
          scheme = scheme,
          host = PubSubGoogleApisHost,
          port = PubSubGoogleApisPort,
          path = s"/v1/projects/${settings.projectId}/subscriptions/$subscription:acknowledge")

        Flow[AcknowledgeRequest].mapAsync(1) { request =>
          for {
            entity <- Marshal(request).to[RequestEntity]
            request = HttpRequest(POST, url, entity = entity)
            done <- if (isEmulated)
              GoogleHttp(mat.system).singleRequest[Done](request)
            else
              GoogleHttp(mat.system).singleAuthenticatedRequest[Done](request)
          } yield done
        }
      }
      .mapMaterializedValue(_ => NotUsed)

  private implicit val acknowledgeResponseUnmarshaller: FromResponseUnmarshaller[Done] =
    Unmarshaller.withMaterializer { implicit ec => implicit mat => (response: HttpResponse) =>
      response.status match {
        case StatusCodes.Success(_) =>
          response.discardEntityBytes().future
        case status =>
          Unmarshal(response.entity).to[String].map { entity =>
            throw new RuntimeException(
              s"Unexpected acknowledge response. Code [$status] Content-type [${response.entity.contentType}] Entity [$entity]")
          }
      }
    }.withDefaultRetry

  private def pool[T: FromResponseUnmarshaller, Ctx](parallelism: Int, host: Option[String])(
      implicit system: ActorSystem): FlowWithContext[HttpRequest, Ctx, Try[T], Ctx, Future[HostConnectionPool]] =
    GoogleHttp().cachedHostConnectionPoolWithContext[T, Ctx](
      host.getOrElse(PubSubGoogleApisHost),
      PubSubGoogleApisPort,
      https = !isEmulated,
      authenticate = !isEmulated,
      parallelism = parallelism)

  def publish[T](topic: String,
      parallelism: Int,
      host: Option[String]): FlowWithContext[PublishRequest, T, PublishResponse, T, NotUsed] =
    FlowWithContext.fromTuples {
      Flow
        .fromMaterializer { (mat, attr) =>
          import mat.executionContext
          implicit val system: ActorSystem = mat.system
          implicit val settings: GoogleSettings = GoogleAttributes.resolveSettings(mat, attr)
          val url: Uri = s"/v1/projects/${settings.projectId}/topics/$topic:publish"
          FlowWithContext[PublishRequest, T]
            .mapAsync(parallelism) { request =>
              Marshal(request)
                .to[RequestEntity]
                .map { entity =>
                  HttpRequest(POST, url, entity = entity)
                }(ExecutionContext.parasitic)
            }
            .via(pool[PublishResponse, T](parallelism, host))
            .map(_.get)
            .asFlow
        }
        .mapMaterializedValue(_ => NotUsed)
    }

  def publish[T](topic: String, parallelism: Int): FlowWithContext[PublishRequest, T, PublishResponse, T, NotUsed] =
    publish(topic, parallelism, None)

  private implicit val publishResponseUnmarshaller: FromResponseUnmarshaller[PublishResponse] =
    Unmarshaller.withMaterializer { implicit ec => implicit mat => (response: HttpResponse) =>
      response.status match {
        case StatusCodes.Success(_) if response.entity.contentType == ContentTypes.`application/json` =>
          Unmarshal(response.entity).to[PublishResponse]
        case status =>
          Unmarshal(response.entity).to[String].map { entity =>
            throw new RuntimeException(
              s"Unexpected publish response. Code [$status] Content-type [${response.entity.contentType}] Entity [$entity]")
          }
      }
    }.withDefaultRetry

}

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

package org.apache.pekko.stream.connectors.googlecloud.bigquery

import org.apache.pekko
import pekko.http.scaladsl.model.StatusCodes.Forbidden
import pekko.http.scaladsl.model.{ ErrorInfo, ExceptionWithErrorInfo, HttpResponse }
import pekko.http.scaladsl.unmarshalling.{ FromResponseUnmarshaller, PredefinedFromEntityUnmarshallers, Unmarshaller }
import pekko.stream.connectors.google.implicits._
import pekko.stream.connectors.google.util.Retry
import pekko.stream.connectors.googlecloud.bigquery.model.ErrorProto
import com.github.plokhotnyuk.jsoniter_scala.core.{ readFromString, writeToString, JsonValueCodec, WriterConfig }
import com.github.plokhotnyuk.jsoniter_scala.macros.JsonCodecMaker

import scala.annotation.nowarn
import scala.util.Try

final case class BigQueryException private (override val info: ErrorInfo, raw: String)
    extends ExceptionWithErrorInfo(info) {
  def getInfo = info
  def getRaw = raw
}

object BigQueryException {

  private[bigquery] def apply(message: String): BigQueryException =
    BigQueryException(ErrorInfo(message), message)

  implicit val fromResponseUnmarshaller: FromResponseUnmarshaller[Throwable] =
    Unmarshaller
      .withMaterializer { implicit ec => implicit mat => (response: HttpResponse) =>
        val HttpResponse(status, _, entity, _) = response: @nowarn("msg=match may not be exhaustive")
        PredefinedFromEntityUnmarshallers.stringUnmarshaller
          .map { raw =>
            // an error that is not JSON is kept as the text that it is
            Try(readFromString[ErrorResponse](raw)).toOption.fold[Throwable](
              BigQueryException(ErrorInfo(status.value, raw), raw)) {
              _.error.fold[Throwable](BigQueryException(ErrorInfo(status.value, status.defaultMessage), raw)) {
                case ErrorProto(reason, _, message) =>
                  val summary = reason.fold(status.value)(reason => s"${response.status.intValue} $reason")
                  val detail = message.getOrElse("")
                  BigQueryException(ErrorInfo(summary, detail), raw)
              }
            }
          }
          .apply(entity)
      }
      .withDefaultRetry
      .mapWithInput {
        case (HttpResponse(Forbidden, _, _, _), ex @ BigQueryException(ErrorInfo(summary, _), _))
            if summary.contains("rateLimitExceeded") =>
          Retry(ex)
        case (_, ex) => ex
      }

  private[bigquery] def apply(error: ErrorProto): BigQueryException = error match {
    case ErrorProto(reason, location, message) =>
      val at = location.fold("")(loc => s" at $loc")
      val summary = reason.fold("")(reason => s"$reason$at")
      val info = ErrorInfo(summary, message.getOrElse(""))
      BigQueryException(info, writeToString(error, WriterConfig.withIndentionStep(2)))
  }

  private final case class ErrorResponse(error: Option[ErrorProto])
  private implicit val errorResponseFormat: JsonValueCodec[ErrorResponse] = JsonCodecMaker.make
}

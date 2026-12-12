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

package org.apache.pekko.stream.connectors.googlecloud.storage.impl

import java.time.OffsetDateTime

import com.github.plokhotnyuk.jsoniter_scala.core.{ JsonReader, JsonValueCodec, JsonWriter }
import com.github.plokhotnyuk.jsoniter_scala.macros.{ CodecMakerConfig, JsonCodecMaker }
import org.apache.pekko
import pekko.http.scaladsl.model.{ ContentType, ContentTypes }
import pekko.stream.connectors.googlecloud.storage._

import scala.util.Try

@pekko.annotation.InternalApi
object Formats {

  private final case class CustomerEncryption(encryptionAlgorithm: String, keySha256: String)

  private final case class Owner(entity: String, entityId: Option[String])

  private final case class ProjectTeam(projectNumber: String, team: String)

  private final case class ObjectAccessControls(kind: String,
      id: String,
      selfLink: String,
      bucket: String,
      `object`: String,
      generation: String,
      entity: String,
      role: String,
      email: String,
      entityId: String,
      domain: String,
      projectTeam: ProjectTeam,
      etag: String)

  /**
   * Google API storage response object
   *
   * https://cloud.google.com/storage/docs/json_api/v1/objects#resource
   */
  private final case class StorageObjectJson(
      bucket: String,
      componentCount: Option[Int],
      customerEncryption: Option[CustomerEncryption],
      etag: String,
      generation: String,
      id: String,
      kind: String,
      kmsKeyName: Option[String],
      mediaLink: String,
      metageneration: String,
      owner: Option[Owner],
      retentionExpirationTime: Option[String],
      selfLink: String,
      size: String,
      timeCreated: String,
      timeDeleted: Option[String],
      timeStorageClassUpdated: String,
      updated: String,
      cacheControl: Option[String],
      contentDisposition: Option[String],
      contentEncoding: Option[String],
      contentLanguage: Option[String],
      contentType: Option[String],
      customTime: Option[String],
      crc32c: Option[String],
      eventBasedHold: Option[Boolean],
      md5Hash: Option[String],
      metadata: Option[Map[String, String]],
      name: String,
      storageClass: String,
      temporaryHold: Option[Boolean],
      acl: Option[List[ObjectAccessControls]])

  /**
   * Google API list bucket response
   *
   * https://cloud.google.com/storage/docs/json_api/v1/objects/list
   */
  private final case class BucketListResultJson(
      kind: String,
      nextPageToken: Option[String],
      prefixes: Option[List[String]],
      items: Option[List[StorageObjectJson]])

  /**
   * Google API rewrite response object
   *
   * https://cloud.google.com/storage/docs/json_api/v1/objects/rewrite
   */
  private final case class RewriteResponseJson(
      kind: String,
      totalBytesRewritten: String,
      objectSize: String,
      done: Boolean,
      rewriteToken: Option[String],
      resource: Option[StorageObjectJson])

  /**
   * Google API bucket response object
   *
   * https://cloud.google.com/storage/docs/json_api/v1/buckets#resource
   */
  private final case class BucketInfoJson(
      name: String,
      location: String,
      kind: String,
      id: String,
      selfLink: String,
      etag: String)

  /** The metadata of an object, as the body of the request that starts a resumable upload. */
  private[impl] final case class ObjectMetadata(metadata: Map[String, String])

  private val storageObjectJsonCodec: JsonValueCodec[StorageObjectJson] = JsonCodecMaker.make

  private val bucketListResultJsonCodec: JsonValueCodec[BucketListResultJson] = JsonCodecMaker.make

  private val rewriteResponseJsonCodec: JsonValueCodec[RewriteResponseJson] = JsonCodecMaker.make

  private val bucketInfoJsonCodec: JsonValueCodec[BucketInfoJson] = JsonCodecMaker.make

  implicit val bucketInfoFormat: JsonValueCodec[BucketInfo] = JsonCodecMaker.make

  // the metadata is written even when it is empty
  private[impl] implicit val objectMetadataFormat: JsonValueCodec[ObjectMetadata] =
    JsonCodecMaker.make(CodecMakerConfig.withTransientEmpty(false).withRequireCollectionFields(true))

  implicit val StorageObjectReads: JsonValueCodec[StorageObject] =
    reader(storageObjectJsonCodec)(storageObjectJsonToStorageObject)

  implicit val BucketListResultReads: JsonValueCodec[BucketListResult] =
    reader(bucketListResultJsonCodec) { res =>
      BucketListResult(
        res.kind,
        res.nextPageToken,
        res.prefixes,
        res.items.getOrElse(List.empty).map(storageObjectJsonToStorageObject))
    }

  implicit val RewriteResponseReads: JsonValueCodec[RewriteResponse] =
    reader(rewriteResponseJsonCodec) { res =>
      val totalBytesRewritten =
        Try(res.totalBytesRewritten.toLong)
          .getOrElse(throw new RuntimeException("Rewrite response totalBytesRewritten is not of Long type"))

      val objectSize =
        Try(res.objectSize.toLong)
          .getOrElse(throw new RuntimeException("Rewrite response objectSize is not of Long type"))

      RewriteResponse(
        res.kind,
        totalBytesRewritten,
        objectSize,
        res.done,
        res.rewriteToken,
        res.resource.map(storageObjectJsonToStorageObject))
    }

  implicit val BucketReads: JsonValueCodec[Bucket] =
    reader(bucketInfoJsonCodec) { res =>
      Bucket(
        res.name,
        res.location,
        res.kind,
        res.id,
        res.selfLink,
        res.etag)
    }

  /** A codec for a type that is only ever read: it reads the JSON as a `J` and converts that. */
  private def reader[J, A <: AnyRef](codec: JsonValueCodec[J])(convert: J => A): JsonValueCodec[A] =
    new JsonValueCodec[A] {
      override def decodeValue(in: JsonReader, default: A): A = {
        val json = codec.decodeValue(in, codec.nullValue)
        if (json == null) in.decodeError("expected a JSON object") else convert(json)
      }
      override def encodeValue(x: A, out: JsonWriter): Unit =
        throw new UnsupportedOperationException("This type is only read from JSON")
      override def nullValue: A = null.asInstanceOf[A]
    }

  private def storageObjectJsonToStorageObject(storageObjectJson: StorageObjectJson): StorageObject = {
    def strToLongOrThrow(str: String, fieldName: String) =
      Try(str.toLong)
        .getOrElse(throw new RuntimeException(s"Storage object $fieldName is not of type Long"))

    def strToDateTimeOrThrow(str: String, fieldName: String) =
      Try(OffsetDateTime.parse(str))
        .getOrElse(throw new RuntimeException(s"Storage object $fieldName is not a valid OffsetDateTime"))

    import storageObjectJson._
    StorageObject(
      kind,
      id,
      name,
      bucket,
      generation.toLong,
      contentType.map(parseContentType).getOrElse(ContentTypes.`application/octet-stream`),
      strToLongOrThrow(size, "size"),
      etag,
      md5Hash.getOrElse(""),
      md5Hash,
      crc32c.getOrElse(""),
      crc32c,
      mediaLink,
      selfLink,
      strToDateTimeOrThrow(updated, "updated"),
      strToDateTimeOrThrow(timeCreated, "timeCreated"),
      timeDeleted.map(td => strToDateTimeOrThrow(td, "timeDeleted")),
      storageClass,
      Option(storageClass),
      contentDisposition,
      contentEncoding,
      contentLanguage,
      strToLongOrThrow(metageneration, "metageneration"),
      temporaryHold,
      eventBasedHold,
      retentionExpirationTime.map(ret => strToDateTimeOrThrow(ret, "retentionExpirationTime")),
      strToDateTimeOrThrow(timeStorageClassUpdated, "retentionExpirationTime"),
      cacheControl,
      customTime.map(ct => strToDateTimeOrThrow(ct, "customTime")),
      metadata,
      componentCount,
      kmsKeyName,
      customerEncryption.map(ce =>
        pekko.stream.connectors.googlecloud.storage
          .CustomerEncryption(ce.encryptionAlgorithm, ce.keySha256)),
      owner.map(o => pekko.stream.connectors.googlecloud.storage.Owner(o.entity, o.entityId)),
      acl.map(
        _.map(a =>
          pekko.stream.connectors.googlecloud.storage.ObjectAccessControls(
            a.kind,
            a.id,
            a.selfLink,
            a.bucket,
            a.`object`,
            a.generation,
            a.entity,
            a.role,
            a.email,
            a.entityId,
            a.domain,
            pekko.stream.connectors.googlecloud.storage
              .ProjectTeam(a.projectTeam.projectNumber, a.projectTeam.team),
            a.etag))))
  }

  private def parseContentType(contentType: String): ContentType =
    ContentType.parse(contentType) match {
      case Left(_)   => throw new RuntimeException(s"Storage object content type $contentType is not supported")
      case Right(ct) => ct
    }
}

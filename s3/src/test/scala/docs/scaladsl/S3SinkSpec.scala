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

package docs.scaladsl

import java.nio.file.{ Files, Paths }
import java.util.Arrays
import java.util.concurrent.{ ConcurrentHashMap, CountDownLatch, TimeUnit }
import org.apache.pekko
import pekko.NotUsed
import pekko.stream.connectors.s3.headers.{ CannedAcl, ServerSideEncryption }
import pekko.stream.connectors.s3.scaladsl.{ S3, S3ClientIntegrationSpec, S3WireMockBase }
import pekko.stream.connectors.s3._
import pekko.stream.scaladsl.{ Sink, Source }
import pekko.util.ByteString
import pekko.util.ccompat.JavaConverters._
import com.github.tomakehurst.wiremock.client.WireMock.{
  aResponse,
  headRequestedFor,
  postRequestedFor,
  put,
  putRequestedFor,
  urlEqualTo
}
import com.github.tomakehurst.wiremock.http.Fault
import com.github.tomakehurst.wiremock.matching.EqualToPattern
import org.scalatest.OptionValues
import org.scalatest.exceptions.TestFailedException

import scala.collection.immutable
import scala.concurrent.Future
import scala.concurrent.duration._

class S3SinkSpec extends S3WireMockBase with S3ClientIntegrationSpec with OptionValues {

  override protected def afterEach(): Unit =
    mock.removeMappings()

  it should "succeed uploading an empty file" in {
    mockUpload(expectedBody = "")

    val s3Sink: Sink[ByteString, Future[MultipartUploadResult]] = S3.multipartUpload(bucket, bucketKey)

    val src = Source.empty[ByteString]

    val result: Future[MultipartUploadResult] = src.runWith(s3Sink)

    result.futureValue shouldBe MultipartUploadResult(url, bucket, bucketKey, etag, None)
  }

  "S3Sink" should "upload a stream of bytes to S3" in {

    mockUpload()

    // #upload
    val file: Source[ByteString, NotUsed] =
      Source.single(ByteString(body))

    val s3Sink: Sink[ByteString, Future[MultipartUploadResult]] =
      S3.multipartUpload(bucket, bucketKey)

    val result: Future[MultipartUploadResult] =
      file.runWith(s3Sink)
    // #upload

    result.futureValue shouldBe MultipartUploadResult(url, bucket, bucketKey, etag, None)
  }

  "S3Sink" should "retry multipart upload initiation after a transient internal server error" in {

    mockMultipartUploadInitiationWithTransientError(body, Right(500))

    val s3Sink: Sink[ByteString, Future[MultipartUploadResult]] = S3.multipartUpload(bucket, bucketKey)

    val result: Future[MultipartUploadResult] = Source.single(ByteString(body)).runWith(s3Sink)

    result.futureValue shouldBe MultipartUploadResult(url, bucket, bucketKey, etag, None)
  }

  "S3Sink" should "retry multipart upload initiation after a transient downstream connection error" in {

    mockMultipartUploadInitiationWithTransientError(body, Left(Fault.CONNECTION_RESET_BY_PEER))

    val s3Sink: Sink[ByteString, Future[MultipartUploadResult]] = S3.multipartUpload(bucket, bucketKey)

    val result: Future[MultipartUploadResult] = Source.single(ByteString(body)).runWith(s3Sink)

    result.futureValue shouldBe MultipartUploadResult(url, bucket, bucketKey, etag, None)
  }

  "S3Sink" should "retry part upload after a transient internal server error" in {

    mockMultipartPartUploadWithTransient500Error(body)

    val s3Sink: Sink[ByteString, Future[MultipartUploadResult]] = S3.multipartUpload(bucket, bucketKey)

    val result: Future[MultipartUploadResult] = Source.single(ByteString(body)).runWith(s3Sink)

    result.futureValue shouldBe MultipartUploadResult(url, bucket, bucketKey, etag, None)
  }

  "S3Sink" should "retry part upload after a transient downstream connection error" in {

    mockMultipartPartUploadWithTransientConnectionError(body)

    val s3Sink: Sink[ByteString, Future[MultipartUploadResult]] = S3.multipartUpload(bucket, bucketKey)

    val result: Future[MultipartUploadResult] = Source.single(ByteString(body)).runWith(s3Sink)

    result.futureValue shouldBe MultipartUploadResult(url, bucket, bucketKey, etag, None)
  }

  "S3Sink" should "retry part upload no more than the configured number of times" in {

    mockMultipartPartUploadWithTransient500Error(body, 2)

    val s3Sink: Sink[ByteString, Future[MultipartUploadResult]] = S3
      .multipartUpload(bucket, bucketKey)
      .withAttributes(
        S3Attributes.settings(
          S3Settings().withMultipartUploadSettings(MultipartUploadSettings(RetrySettings(1, 0.seconds, 0.seconds,
            0.0)))))

    val result: Future[MultipartUploadResult] = Source.single(ByteString(body)).runWith(s3Sink)

    val failure = intercept[TestFailedException] {
      result.futureValue
    }

    failure.cause.value.getClass shouldBe classOf[FailedUpload]
  }

  "S3Sink" should "be able to retry a disk-buffered part upload an arbitrary number of times" in {

    val numFailures = 5
    mockMultipartPartUploadWithTransient500Error(body, numFailures)

    val s3Sink: Sink[ByteString, Future[MultipartUploadResult]] = S3
      .multipartUpload(bucket, bucketKey)
      .withAttributes(
        S3Attributes.settings(
          S3Settings()
            .withMultipartUploadSettings(MultipartUploadSettings(RetrySettings(numFailures, 0.seconds, 0.seconds, 0.0)))
            .withBufferType(DiskBufferType(Paths.get("")))))

    val result: Future[MultipartUploadResult] = Source.single(ByteString(body)).runWith(s3Sink)

    result.futureValue shouldBe MultipartUploadResult(url, bucket, bucketKey, etag, None)
  }

  it should "preserve part ordering during multi-chunk disk-buffered multipart upload with parallelism > 1" in {
    val chunkSize = S3.MinChunkSize
    val frameSize = 64 * 1024
    val part1Frames = chunkSize / frameSize
    val part2Frames = 2
    val part2Size = part2Frames * frameSize
    val part1Frame = ByteString(Array.fill[Byte](frameSize)(1.toByte))
    val part2Frame = ByteString(Array.fill[Byte](frameSize)(2.toByte))
    val expectedPart1 = Array.fill[Byte](chunkSize)(1.toByte)
    val expectedPart2 = Array.fill[Byte](part2Size)(2.toByte)

    val tmpDir = Files.createTempDirectory("S3SinkSpec-disk-order")
    try {
      for (attempt <- 1 to 10) {
        _wireMockServer.resetAll()
        mockMultipartInitiation()
        mock.register(
          put(urlEqualTo(s"/$bucketKey?partNumber=1&uploadId=$uploadId"))
            .willReturn(
              aResponse()
                .withStatus(200)
                .withHeader("ETag", "\"" + etag + "\"")))
        mock.register(
          put(urlEqualTo(s"/$bucketKey?partNumber=2&uploadId=$uploadId"))
            .willReturn(
              aResponse()
                .withStatus(200)
                .withHeader("ETag", "\"" + etag + "\"")))
        mockMultipartCompletion()

        val source = Source(Vector.fill(part1Frames)(part1Frame) ++ Vector.fill(part2Frames)(part2Frame))
        val s3Sink = S3
          .multipartUpload(bucket, bucketKey, chunkSize = chunkSize, chunkingParallelism = 4)
          .withAttributes(
            S3Attributes.settings(
              S3Settings().withBufferType(DiskBufferType(tmpDir))))

        val result = source.runWith(s3Sink)
        result.futureValue shouldBe MultipartUploadResult(url, bucket, bucketKey, etag, None)

        val part1Requests = mock.find(putRequestedFor(urlEqualTo(s"/$bucketKey?partNumber=1&uploadId=$uploadId")))
        val part2Requests = mock.find(putRequestedFor(urlEqualTo(s"/$bucketKey?partNumber=2&uploadId=$uploadId")))
        withClue(s"attempt=$attempt part1") {
          part1Requests.size() shouldBe 1
          part1Requests.get(0).getBody.length shouldBe chunkSize
          Arrays.equals(part1Requests.get(0).getBody, expectedPart1) shouldBe true
        }
        withClue(s"attempt=$attempt part2") {
          part2Requests.size() shouldBe 1
          part2Requests.get(0).getBody.length shouldBe part2Size
          Arrays.equals(part2Requests.get(0).getBody, expectedPart2) shouldBe true
        }
      }
    } finally {
      val entries = Files.list(tmpDir)
      try {
        entries.forEach(Files.deleteIfExists(_))
      } finally {
        entries.close()
      }
      Files.deleteIfExists(tmpDir)
    }
  }

  it should "preserve part and context ordering during multi-chunk multipartUploadWithContext with parallelism > 1" in {
    val chunkSize = S3.MinChunkSize
    val frameSize = 64 * 1024
    val part1Frames = chunkSize / frameSize
    val part2Frames = 2
    val part2Size = part2Frames * frameSize
    val part1Frame = ByteString(Array.fill[Byte](frameSize)(3.toByte))
    val part2Frame = ByteString(Array.fill[Byte](frameSize)(4.toByte))
    val expectedPart1 = Array.fill[Byte](chunkSize)(3.toByte)
    val expectedPart2 = Array.fill[Byte](part2Size)(4.toByte)

    _wireMockServer.resetAll()
    mockMultipartInitiation()
    mock.register(
      put(urlEqualTo(s"/$bucketKey?partNumber=1&uploadId=$uploadId"))
        .willReturn(
          aResponse()
            .withStatus(200)
            .withHeader("ETag", "\"" + etag + "\"")))
    mock.register(
      put(urlEqualTo(s"/$bucketKey?partNumber=2&uploadId=$uploadId"))
        .willReturn(
          aResponse()
            .withStatus(200)
            .withHeader("ETag", "\"" + etag + "\"")))
    mockMultipartCompletion()

    val partContexts = new ConcurrentHashMap[Int, Set[String]]()
    val contextsRecorded = new CountDownLatch(2)
    val contextSink = Sink.foreach[(UploadPartResponse, immutable.Iterable[String])] {
      case (part, ctxs) =>
        partContexts.put(part.partNumber, ctxs.toSet)
        contextsRecorded.countDown()
    }

    val source = Source(
      Vector.fill(part1Frames)((part1Frame, "p1")) ++ Vector.fill(part2Frames)((part2Frame, "p2")))
    val s3Sink = S3.multipartUploadWithContext[String](
      bucket,
      bucketKey,
      contextSink,
      chunkSize = chunkSize,
      chunkingParallelism = 4)

    val result = source.runWith(s3Sink)
    result.futureValue shouldBe MultipartUploadResult(url, bucket, bucketKey, etag, None)

    val part1Requests = mock.find(putRequestedFor(urlEqualTo(s"/$bucketKey?partNumber=1&uploadId=$uploadId")))
    val part2Requests = mock.find(putRequestedFor(urlEqualTo(s"/$bucketKey?partNumber=2&uploadId=$uploadId")))
    part1Requests.size() shouldBe 1
    part1Requests.get(0).getBody.length shouldBe chunkSize
    Arrays.equals(part1Requests.get(0).getBody, expectedPart1) shouldBe true
    part2Requests.size() shouldBe 1
    part2Requests.get(0).getBody.length shouldBe part2Size
    Arrays.equals(part2Requests.get(0).getBody, expectedPart2) shouldBe true

    contextsRecorded.await(5, TimeUnit.SECONDS) shouldBe true
    partContexts.asScala.toMap shouldBe Map(1 -> Set("p1"), 2 -> Set("p2"))
  }

  it should "upload a stream of bytes to S3 with custom headers" in {

    mockUpload()

    val s3Sink: Sink[ByteString, Future[MultipartUploadResult]] =
      S3.multipartUploadWithHeaders(bucket,
        bucketKey,
        s3Headers = S3Headers().withCannedAcl(CannedAcl.AuthenticatedRead))

    val result: Future[MultipartUploadResult] = Source.single(ByteString(body)).runWith(s3Sink)

    result.futureValue shouldBe MultipartUploadResult(url, bucket, bucketKey, etag, None)
  }

  it should "fail if request returns 404" in {

    mock404s()

    val result = Source
      .single(ByteString("some contents"))
      .runWith(S3.multipartUpload("nonexisting-bucket", "nonexisting_file.xml"))

    result.failed.futureValue.getMessage shouldBe "No key found"
  }

  it should "fail if part upload requests fail perpetually" in {

    mockUnrecoverableMultipartPartUploadFailure()

    val result = Source
      .single(ByteString(body))
      .runWith(S3.multipartUpload(bucket, bucketKey))

    val exception = result.failed.futureValue
    exception shouldBe a[FailedUpload]
    result.failed.futureValue.getMessage should startWith("Upload part 1 request failed")
  }

  it should "copy a file from source bucket to target bucket when expected content length is less then chunk size" in {
    mockCopy()

    // #multipart-copy
    val result: Future[MultipartUploadResult] =
      S3.multipartCopy(bucket, bucketKey, targetBucket, targetBucketKey).run()
    // #multipart-copy

    result.futureValue shouldBe MultipartUploadResult(targetUrl, targetBucket, targetBucketKey, etag, None)
  }

  it should "copy a file from source bucket to target bucket when expected content length is equal to chunk size" in {
    mockCopyMinChunkSize()

    val result = S3.multipartCopy(bucket, bucketKey, targetBucket, targetBucketKey).run()
    result.futureValue shouldBe MultipartUploadResult(targetUrl, targetBucket, targetBucketKey, etag, None)
  }

  it should "copy an empty file from source bucket to target bucket" in {
    mockCopy(expectedContentLength = 0)

    val result = S3.multipartCopy(bucket, bucketKey, targetBucket, targetBucketKey).run()
    result.futureValue shouldBe MultipartUploadResult(targetUrl, targetBucket, targetBucketKey, etag, None)
  }

  it should "copy a file from source bucket to target bucket with SSE" in {
    mockCopySSE()

    // #multipart-copy-sse
    val keys = ServerSideEncryption
      .customerKeys(sseCustomerKey)
      .withMd5(sseCustomerMd5Key)

    val result: Future[MultipartUploadResult] =
      S3.multipartCopy(bucket,
        bucketKey,
        targetBucket,
        targetBucketKey,
        s3Headers = S3Headers().withServerSideEncryption(keys))
        .run()
    // #multipart-copy-sse

    result.futureValue shouldBe MultipartUploadResult(targetUrl, targetBucket, targetBucketKey, etag, None)
  }

  it should "copy a file from source bucket to target bucket with custom header" in {
    mockCopySSE()

    val requestPayerHeader = "x-amz-request-payer"
    val requestPayerHeaderValue = "requester"
    val storageClassHeader = "x-amz-storage-class"
    val storageClassHeaderValue = "STANDARD_IA"

    val keys = ServerSideEncryption
      .customerKeys(sseCustomerKey)
      .withMd5(sseCustomerMd5Key)
    val sseCAlgorithmHeader = "x-amz-server-side-encryption-customer-algorithm"
    val sseCAlgorithmHeaderValue = "AES256"
    val sseCKeyHeader = "x-amz-server-side-encryption-customer-key"
    val sseCKeyHeaderValue = sseCustomerKey
    val sseCSourceAlgorithmHeader = "x-amz-copy-source-server-side-encryption-customer-algorithm"
    val sseCSourceAlgorithmHeaderValue = "AES256"
    val sseCSourceKeyHeader = "x-amz-copy-source-server-side-encryption-customer-key"
    val sseCKeyHeaderMd5 = "x-amz-server-side-encryption-customer-key-MD5"
    val sseCKeyHeaderMd5Value = "md5"
    val sseCSourceKeyHeaderValue = sseCustomerKey

    val result =
      S3.multipartCopy(
        bucket,
        bucketKey,
        targetBucket,
        targetBucketKey,
        s3Headers = S3Headers()
          .withServerSideEncryption(keys)
          .withCustomHeaders(
            Map(
              requestPayerHeader -> requestPayerHeaderValue,
              storageClassHeader -> storageClassHeaderValue
            )
          )
      )
        .run()

    result.futureValue shouldBe MultipartUploadResult(targetUrl, targetBucket, targetBucketKey, etag, None)

    mock.verifyThat(
      headRequestedFor(urlEqualTo(s"/$bucketKey"))
        .withHeader(sseCAlgorithmHeader, new EqualToPattern(sseCAlgorithmHeaderValue))
        .withHeader(sseCKeyHeader, new EqualToPattern(sseCKeyHeaderValue))
        .withHeader(requestPayerHeader, new EqualToPattern(requestPayerHeaderValue)))

    mock.verifyThat(
      postRequestedFor(urlEqualTo(s"/$targetBucketKey?uploads"))
        .withHeader(sseCAlgorithmHeader, new EqualToPattern(sseCAlgorithmHeaderValue))
        .withHeader(sseCKeyHeader, new EqualToPattern(sseCKeyHeaderValue))
        .withHeader(requestPayerHeader, new EqualToPattern(requestPayerHeaderValue)))

    mock.verifyThat(
      putRequestedFor(urlEqualTo(s"/$targetBucketKey?partNumber=1&uploadId=$uploadId"))
        .withHeader(sseCAlgorithmHeader, new EqualToPattern(sseCAlgorithmHeaderValue))
        .withHeader(sseCKeyHeader, new EqualToPattern(sseCKeyHeaderValue))
        .withHeader(sseCSourceAlgorithmHeader, new EqualToPattern(sseCSourceAlgorithmHeaderValue))
        .withHeader(sseCSourceKeyHeader, new EqualToPattern(sseCSourceKeyHeaderValue))
        .withHeader(requestPayerHeader, new EqualToPattern(requestPayerHeaderValue))
        .withoutHeader(storageClassHeader)
    )

    // SSE headers only
    mock.verifyThat(
      postRequestedFor(urlEqualTo(s"/$targetBucketKey?uploadId=$uploadId"))
        .withHeader(sseCAlgorithmHeader, new EqualToPattern(sseCAlgorithmHeaderValue))
        .withHeader(sseCKeyHeader, new EqualToPattern(sseCKeyHeaderValue))
        .withHeader(sseCKeyHeaderMd5, new EqualToPattern(sseCKeyHeaderMd5Value))
        .withoutHeader(requestPayerHeader))

  }

  it should "copy a file from source bucket to target bucket when expected content length is greater then chunk size" in {
    mockCopyMulti()

    val result = S3.multipartCopy(bucket, bucketKey, targetBucket, targetBucketKey).run()
    result.futureValue shouldBe MultipartUploadResult(targetUrl, targetBucket, targetBucketKey, etag, None)
  }

  it should "copy a file from source bucket to target bucket with source version id provided" in {
    mockCopyVersioned()

    // #multipart-copy-with-source-version
    val result: Future[MultipartUploadResult] =
      S3.multipartCopy(bucket,
        bucketKey,
        targetBucket,
        targetBucketKey,
        sourceVersionId = Some("3/L4kqtJlcpXroDTDmJ+rmSpXd3dIbrHY+MTRCxf3vjVBH40Nr8X8gdRQBpUMLUo"))
        .run()
    // #multipart-copy-with-source-version

    result.futureValue shouldBe MultipartUploadResult(
      targetUrl,
      targetBucket,
      targetBucketKey,
      etag,
      Some("43jfkodU8493jnFJD9fjj3HHNVfdsQUIFDNsidf038jfdsjGFDSIRp"))
  }

  override protected def afterAll(): Unit = {
    super.afterAll()
    stopWireMockServer()
  }
}

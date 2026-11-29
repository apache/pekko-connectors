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

package org.apache.pekko.stream.connectors.google.firebase.fcm.v1.impl

import com.github.plokhotnyuk.jsoniter_scala.core.{ readFromString, writeToString, JsonReaderException }
import org.apache.pekko
import pekko.stream.connectors.google.firebase.fcm.v1.models._
import org.scalatest.matchers.should.Matchers
import org.scalatest.wordspec.AnyWordSpec

class FcmJsonSupportSpec extends AnyWordSpec with Matchers {
  import FcmJsonSupport._

  private val message = FcmNotification(
    data = Some(Map("key" -> "value")),
    notification = Some(BasicNotification("title", "body", Some("https://example.org/image.png"))),
    android = Some(
      AndroidConfig(
        collapse_key = Some("collapse"),
        priority = Some(High),
        ttl = Some("3.5s"),
        data = Some(Map.empty),
        notification = Some(
          AndroidNotification(
            title = Some("android \"title\""),
            body_loc_args = Some(Seq("a", "b")),
            title_loc_args = Some(Seq.empty),
            sticky = Some(true),
            notification_priority = Some(PriorityMax),
            visibility = Some(Secret),
            notification_count = Some(3),
            light_settings = Some(LightSettings(Some(Color(1.0, 0.5, 0.25, 0.0)), Some("1s"), None)),
            image = Some("https://example.org/android.png"))),
        fcm_options = Some(FcmOptions("android-label")),
        direct_boot_ok = Some(false))),
    webpush = Some(
      WebPushConfig(
        headers = Some(Map("TTL" -> "60")),
        notification = Some("""{ "title": "web", "actions": [ { "action": "open" } ] }"""),
        fcm_options = Some(WebPushFcmOptions(link = Some("https://example.org"))))),
    apns = Some(
      ApnsConfig(
        payload = Some("""{"aps":{"alert":"hello world","badge":1}}"""),
        fcm_options = Some(ApnsFcmOptions(Some("apns-label"), Some("https://example.org/apns.png"))))),
    fcm_options = Some(FcmOptions("label")),
    topic = Some("news"))

  private val messageJson =
    """{"validate_only":true,"message":{""" +
    """"data":{"key":"value"},""" +
    """"notification":{"title":"title","body":"body","image":"https://example.org/image.png"},""" +
    """"android":{"collapse_key":"collapse","priority":"HIGH","ttl":"3.5s","data":{},""" +
    """"notification":{"title":"android \"title\"","body_loc_args":["a","b"],"title_loc_args":[],"sticky":true,""" +
    """"notification_priority":"PRIORITY_MAX","visibility":"SECRET","notification_count":3,""" +
    """"light_settings":{"color":{"red":1.0,"green":0.5,"blue":0.25,"alpha":0.0},"light_on_duration":"1s"},""" +
    """"image":"https://example.org/android.png"},""" +
    """"fcm_options":{"analytics_label":"android-label"},"direct_boot_ok":false},""" +
    """"webpush":{"headers":{"TTL":"60"},""" +
    """"notification":{ "title": "web", "actions": [ { "action": "open" } ] },""" +
    """"fcm_options":{"link":"https://example.org"}},""" +
    """"apns":{"payload":{"aps":{"alert":"hello world","badge":1}},""" +
    """"fcm_options":{"analytics_label":"apns-label","image":"https://example.org/apns.png"}},""" +
    """"fcm_options":{"analytics_label":"label"},""" +
    """"topic":"news"}}"""

  "The FCM JSON protocol" should {

    "write a message as the FCM API expects it" in {
      writeToString(FcmSend(validate_only = true, message)) shouldBe messageJson
    }

    "leave out everything that is not set" in {
      writeToString(FcmSend(validate_only = false, FcmNotification.empty)) shouldBe
      """{"validate_only":false,"message":{}}"""
    }

    "read back the message that it wrote" in {
      // the JSON that is given as text comes back without the whitespace between its tokens
      val expected = message.copy(webpush =
        message.webpush.map(_.copy(notification = Some("""{"title":"web","actions":[{"action":"open"}]}"""))))
      readFromString[FcmSend](messageJson) shouldBe FcmSend(validate_only = true, expected)
    }

    "tell the kinds of FCM options apart by their fields" in {
      readFromString[FcmOption]("""{"analytics_label":"label"}""") shouldBe FcmOptions("label")
      readFromString[FcmOption]("""{"analytics_label":"label","image":"i"}""") shouldBe
      ApnsFcmOptions(Some("label"), Some("i"))
      readFromString[FcmOption]("""{"link":"l"}""") shouldBe WebPushFcmOptions(None, Some("l"))
      a[JsonReaderException] should be thrownBy readFromString[FcmOption]("{}")
    }

    "refuse a priority that it does not know" in {
      val json = """{"validate_only":true,"message":{"android":{"priority":"URGENT"}}}"""
      (the[JsonReaderException] thrownBy readFromString[FcmSend](json)).getMessage should include(
        "AndroidMessagePriority expected, but we get URGENT")
    }

    "refuse to write a payload that is not JSON" in {
      val broken = FcmNotification.empty.withApnsConfig(ApnsConfig(payload = Some("""{"aps":"""")))
      a[JsonReaderException] should be thrownBy writeToString(FcmSend(validate_only = false, broken))
    }

    "read the name of a sent message" in {
      readFromString[FcmSuccessResponse]("""{"name": "projects/p/messages/1", "other": 1}""") shouldBe
      FcmSuccessResponse("projects/p/messages/1")
      a[JsonReaderException] should be thrownBy readFromString[FcmSuccessResponse]("""{"other": 1}""")
    }

    "keep an error response as compact JSON" in {
      val json =
        """{
          |  "error": {
          |    "code": 400,
          |    "message": "The registration token is not a valid FCM registration token",
          |    "details": [ { "errorCode": "INVALID_ARGUMENT", "quote": "a \" b" } ]
          |  }
          |}""".stripMargin
      readFromString[FcmErrorResponse](json) shouldBe FcmErrorResponse(
        """{"error":{"code":400,"message":"The registration token is not a valid FCM registration token",""" +
        """"details":[{"errorCode":"INVALID_ARGUMENT","quote":"a \" b"}]}}""")
    }
  }
}

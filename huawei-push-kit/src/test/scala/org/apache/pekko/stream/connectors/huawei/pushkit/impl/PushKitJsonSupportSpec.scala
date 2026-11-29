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

package org.apache.pekko.stream.connectors.huawei.pushkit.impl

import com.github.plokhotnyuk.jsoniter_scala.core.{ readFromString, writeToString, JsonReaderException }
import org.apache.pekko
import pekko.http.scaladsl.model.{ ContentTypes, HttpEntity }
import pekko.http.scaladsl.unmarshalling.Unmarshal
import pekko.actor.ActorSystem
import pekko.stream.connectors.huawei.pushkit.impl.HmsTokenApi.OAuthResponse
import pekko.stream.connectors.huawei.pushkit.models._
import pekko.testkit.TestKit
import org.scalatest.BeforeAndAfterAll
import org.scalatest.concurrent.ScalaFutures
import org.scalatest.matchers.should.Matchers
import org.scalatest.wordspec.AnyWordSpecLike

class PushKitJsonSupportSpec
    extends TestKit(ActorSystem("PushKitJsonSupportSpec"))
    with AnyWordSpecLike
    with Matchers
    with ScalaFutures
    with BeforeAndAfterAll {
  import PushKitJsonSupport._

  override def afterAll(): Unit =
    TestKit.shutdownActorSystem(system)

  private val message = PushKitNotification(
    data = Some("""{"key":"value"}"""),
    notification = Some(BasicNotification(Some("title"), Some("body"), None)),
    android = Some(
      AndroidConfig(
        collapse_key = Some(-1),
        ttl = Some("86400s"),
        data = Some("android data"),
        notification = Some(
          AndroidNotification(
            title = Some("android \"title\""),
            default_sound = Some(true),
            click_action = Some(ClickAction(`type` = Some(2), url = Some("https://example.org"))),
            body_loc_args = Some(Seq("a", "b")),
            title_loc_args = Some(Seq.empty),
            multi_lang_key = Some("""{ "title_key": { "en": "Hello" } }"""),
            style = Some(1),
            badge = Some(BadgeNotification(add_num = Some(1), `class` = Some("org.example.Main"))),
            light_settings = Some(LightSettings(Some(Color(Some(1.0f), Some(0.5f), None, None)), Some("1s"), None)),
            foreground_show = Some(false),
            buttons = Some(Seq(Button(name = Some("open"), action_type = Some(0)))))))),
    apns = Some(
      ApnsConfig(
        hms_options = Some("""{"target_user_type":1}"""),
        headers = Some("""{"apns-priority":"10"}"""),
        payload = Some("""{"aps":{"alert":"hello world","badge":1}}"""))),
    webpush = Some(
      WebConfig(
        hms_options = Some("""{"link":"https://example.org"}"""),
        headers = Some(Map("ttl" -> "60")),
        notification = Some(
          WebNotification(
            title = Some("web"),
            vibrate = Some(Seq(100, 200)),
            renotify = Some(true),
            timestamp = Some(1700000000000L),
            actions = Some(Seq(WebActions(action = Some("open"), title = Some("Open")))))))),
    token = Some(Seq("token-1", "token-2")))

  private val messageJson =
    """{"validate_only":true,"message":{""" +
    """"data":"{\"key\":\"value\"}",""" +
    """"notification":{"title":"title","body":"body"},""" +
    """"android":{"collapse_key":-1,"ttl":"86400s","data":"android data",""" +
    """"notification":{"title":"android \"title\"","default_sound":true,""" +
    """"click_action":{"type":2,"url":"https://example.org"},""" +
    """"body_loc_args":["a","b"],"title_loc_args":[],""" +
    """"multi_lang_key":{ "title_key": { "en": "Hello" } },""" +
    """"style":1,"badge":{"add_num":1,"class":"org.example.Main"},""" +
    """"light_settings":{"color":{"alpha":1.0,"red":0.5},"light_on_duration":"1s"},""" +
    """"foreground_show":false,"buttons":[{"name":"open","action_type":0}]}},""" +
    """"apns":{"hms_options":{"target_user_type":1},"headers":{"apns-priority":"10"},""" +
    """"payload":{"aps":{"alert":"hello world","badge":1}}},""" +
    """"webpush":{"hms_options":{"link":"https://example.org"},"headers":{"ttl":"60"},""" +
    """"notification":{"title":"web","vibrate":[100,200],"renotify":true,"timestamp":1700000000000,""" +
    """"actions":[{"action":"open","title":"Open"}]}},""" +
    """"token":["token-1","token-2"]}}"""

  "The Push Kit JSON protocol" should {

    "write a message as the Push Kit API expects it" in {
      writeToString(PushKitSend(validate_only = true, message)) shouldBe messageJson
    }

    "leave out everything that is not set" in {
      writeToString(PushKitSend(validate_only = false, PushKitNotification.empty)) shouldBe
      """{"validate_only":false,"message":{}}"""
    }

    "read back the message that it wrote" in {
      // the JSON that is given as text comes back without the whitespace between its tokens
      val expected = message.copy(android = message.android.map(android =>
        android.copy(notification =
          android.notification.map(_.copy(multi_lang_key = Some("""{"title_key":{"en":"Hello"}}"""))))))
      readFromString[PushKitSend](messageJson) shouldBe PushKitSend(validate_only = true, expected)
    }

    "refuse to write a payload that is not JSON" in {
      val broken = PushKitNotification.empty.copy(apns = Some(ApnsConfig(payload = Some("""{"aps":""""))))
      a[JsonReaderException] should be thrownBy writeToString(PushKitSend(validate_only = false, broken))
    }

    "read the response to a sent message" in {
      readFromString[PushKitResponse]("""{"code":"80000000","msg":"Success","requestId":"1357"}""") shouldBe
      PushKitResponse("80000000", "Success", "1357")
      readFromString[PushKitResponse]("""{"code":"80000000","msg":"Success"}""") shouldBe
      PushKitResponse("80000000", "Success", null)
      a[JsonReaderException] should be thrownBy readFromString[PushKitResponse]("""{"requestId":"1357"}""")
    }

    "keep an error response as compact JSON" in {
      val json =
        """{
          |  "code": "80100003",
          |  "msg": "Illegal payload: \" {",
          |  "requestId": "1357"
          |}""".stripMargin
      readFromString[ErrorResponse](json) shouldBe ErrorResponse(
        """{"code":"80100003","msg":"Illegal payload: \" {","requestId":"1357"}""")
    }

    "read an access token response" in {
      val entity = HttpEntity(
        ContentTypes.`application/json`,
        """{"access_token":"a-token","token_type":"Bearer","expires_in":3600}""")
      Unmarshal(entity).to[OAuthResponse].futureValue shouldBe OAuthResponse("a-token", "Bearer", 3600)
    }

    "not quote an access token response that it cannot read" in {
      val entity = HttpEntity(ContentTypes.`application/json`, """{"access_token":"a-secret-token","expires_in":""}""")
      val failure = Unmarshal(entity).to[OAuthResponse].failed.futureValue
      failure shouldBe a[JsonReaderException]
      // the hex dump that jsoniter-scala appends by default shows the text next to the bytes
      (failure.getMessage should not).include("a-secret-token")
      (failure.getMessage should not).include("+----")
    }
  }
}

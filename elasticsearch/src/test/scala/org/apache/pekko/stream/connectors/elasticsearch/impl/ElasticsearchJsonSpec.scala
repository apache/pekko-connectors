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

package org.apache.pekko.stream.connectors.elasticsearch.impl

import com.github.plokhotnyuk.jsoniter_scala.core.JsonReaderException
import org.scalatest.matchers.should.Matchers
import org.scalatest.wordspec.AnyWordSpec

class ElasticsearchJsonSpec extends AnyWordSpec with Matchers {

  "actionLine" should {
    "write the fields in the order given, text escaped and numbers as they are" in {
      ElasticsearchJson.actionLine("index", Seq("_index" -> "a \"b\"", "version" -> 3L, "_id" -> "1")) shouldBe
      """{"index":{"_index":"a \"b\"","version":3,"_id":"1"}}"""
    }

    "write an action without fields" in {
      ElasticsearchJson.actionLine("create", Seq.empty) shouldBe """{"create":{}}"""
    }

    "write the last of the fields that have the same name" in {
      ElasticsearchJson.actionLine("index", Seq("_index" -> "a", "_id" -> "1", "_index" -> "b")) shouldBe
      """{"index":{"_id":"1","_index":"b"}}"""
    }
  }

  "singleLine" should {
    "leave a document that is on one line as it is" in {
      val json = """{"title": "a\nb", "price": 10}"""
      (ElasticsearchJson.singleLine(json) should be).theSameInstanceAs(json)
    }

    "take the line breaks out of a document" in {
      ElasticsearchJson.singleLine("{\n  \"title\": \"a\\nb\",\r\n  \"price\": 10\n}") shouldBe
      """{  "title": "a\nb",  "price": 10}"""
    }

    "refuse text that is not JSON" in {
      a[JsonReaderException] should be thrownBy ElasticsearchJson.singleLine("""{"title":""")
    }
  }
}

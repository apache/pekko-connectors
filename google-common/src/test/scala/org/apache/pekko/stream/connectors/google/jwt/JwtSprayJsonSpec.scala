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

package org.apache.pekko.stream.connectors.google.jwt

import org.scalatest.matchers.should.Matchers
import org.scalatest.wordspec.AnyWordSpec
import pdi.jwt.{ JwtAlgorithm, JwtClaim }

import java.security.KeyPairGenerator
import java.time.{ Clock, Instant, ZoneOffset }

class JwtSprayJsonSpec extends AnyWordSpec with Matchers {

  private val clock = Clock.fixed(Instant.ofEpochSecond(1000), ZoneOffset.UTC)
  private val jwt = JwtSprayJson(clock)

  "JwtSprayJson" should {

    "decode a claim that it has encoded" in {
      val generator = KeyPairGenerator.getInstance("RSA")
      generator.initialize(2048)
      val keyPair = generator.generateKeyPair()
      val claim = JwtClaim(
        content = """{"scope":"a b"}""",
        issuer = Some("issuer"),
        audience = Some(Set("audience")),
        expiration = Some(2000L),
        issuedAt = Some(1000L))

      val token = jwt.encode(claim, keyPair.getPrivate, JwtAlgorithm.RS256)

      jwt.decode(token, keyPair.getPublic, Seq(JwtAlgorithm.RS256)).get shouldBe claim
    }

    "not support parsing JWKs" in {
      (the[UnsupportedOperationException] thrownBy jwt.parseJwk("{}") should have).message("parseJwk is not supported")
      (the[UnsupportedOperationException] thrownBy
      jwt.parseJwkSet("""{"keys":[]}""") should have).message("parseJwkSet is not supported")
    }
  }
}

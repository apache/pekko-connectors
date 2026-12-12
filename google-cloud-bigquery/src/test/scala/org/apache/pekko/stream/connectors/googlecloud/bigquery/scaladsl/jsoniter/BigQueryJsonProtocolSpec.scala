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

package org.apache.pekko.stream.connectors.googlecloud.bigquery.scaladsl.jsoniter

import org.scalatest.matchers.should.Matchers
import org.scalatest.wordspec.AnyWordSpecLike
import com.github.plokhotnyuk.jsoniter_scala.core.{ readFromString, writeToString, JsonReaderException }

class BigQueryJsonProtocolSpec extends BigQueryJsonProtocol with AnyWordSpecLike with Matchers {

  val json = """{
               |  "f": [
               |    {
               |      "v": "Peter"
               |    },
               |    {
               |      "v": [
               |        {
               |          "v": {
               |            "f": [
               |              {
               |                "v": "street1"
               |              },
               |              {
               |                "v": "city1"
               |              }
               |            ]
               |          }
               |        },
               |        {
               |          "v": {
               |            "f": [
               |              {
               |                "v": "street2"
               |              },
               |              {
               |                "v": "city2"
               |              }
               |            ]
               |          }
               |        }
               |      ]
               |    }
               |  ]
               |}
               |""".stripMargin

  case class Record(name: Option[String], addresses: Seq[Address])
  case class Address(street: Option[String], city: Option[String])

  implicit val addressFormat: BigQueryRootJsonFormat[Address] = bigQueryJsonFormat2(Address.apply)
  implicit val recordFormat: BigQueryRootJsonFormat[Record] = bigQueryJsonFormat2(Record.apply)

  case class Cells(int: Int, long: Long, big: BigDecimal, flag: Boolean, text: Option[String], numbers: List[Int])

  implicit val cellsFormat: BigQueryRootJsonFormat[Cells] = bigQueryJsonFormat6(Cells.apply)

  private def read[T](json: String)(implicit reader: BigQueryRootJsonReader[T]): T =
    readFromString(json)(BigQueryRootCodecs.reading(reader))

  private def write[T](row: T)(implicit writer: BigQueryRootJsonWriter[T]): String =
    writeToString(row)(BigQueryRootCodecs.writing(writer))

  "BigQueryJsonProtocol" should {

    "parse nested case classes" in {
      read[Record](json) shouldEqual Record(Some("Peter"),
        Seq(Address(Some("street1"), Some("city1")),
          Address(Some("street2"), Some("city2"))))
    }

    "parse cells that are sent as strings, and skip what it does not know" in {
      val row =
        """{"kind":"row","f":[{"v":"1"},{"v":"9007199254740993"},{"v":"1.5"},{"v":"true"},{"v":null},
          |{"x":{"y":[1]},"v":[{"v":"2"},{"v":3}]},{"v":"extra"}]}""".stripMargin
      read[Cells](row) shouldEqual Cells(1, 9007199254740993L, BigDecimal("1.5"), flag = true, None, List(2, 3))
    }

    "parse whole numbers in any notation, and refuse those that are not whole or out of range" in {
      read[(Int, Long, Short)]("""{"f":[{"v":"1.0"},{"v":"1E3"},{"v":-7}]}""") shouldEqual ((1, 1000L, (-7).toShort))
      a[JsonReaderException] should be thrownBy read[Tuple1[Int]]("""{"f":[{"v":"1.5"}]}""")
      a[JsonReaderException] should be thrownBy read[Tuple1[Int]]("""{"f":[{"v":"2147483648"}]}""")
      a[JsonReaderException] should be thrownBy read[Tuple1[Long]]("""{"f":[{"v":"9223372036854775808"}]}""")
      a[JsonReaderException] should be thrownBy read[Tuple1[Byte]]("""{"f":[{"v":"128"}]}""")
    }

    "parse floating point numbers that are sent as strings or as numbers" in {
      read[(Double, Float, Double)](
        """{"f":[{"v":"0.14965441544104874"},{"v":"0.9501375"},{"v":2.5e-3}]}""") shouldEqual
      ((0.14965441544104874, 0.9501375f, 0.0025))
      a[JsonReaderException] should be thrownBy read[Tuple1[Double]]("""{"f":[{"v":"abc"}]}""")
    }

    "parse a Float as the nearest Float, rather than as the Float nearest to the nearest Double" in {
      // just under half way between two Floats: as a Double it is exactly half way, which rounds up
      val nearest = java.lang.Float.intBitsToFloat(0x3F800001)
      read[Tuple1[Float]]("""{"f":[{"v":"1.00000017881393432617187499"}]}""") shouldEqual Tuple1(nearest)
      read[Tuple1[Float]]("""{"f":[{"v":1.00000017881393432617187499}]}""") shouldEqual Tuple1(nearest)
      ("1.00000017881393432617187499".toDouble.toFloat should not).equal(nearest)
    }

    "parse a tuple" in {
      read[(String, Option[Int])]("""{"f":[{"v":"a"},{"v":"1"}]}""") shouldEqual (("a", Some(1)))
    }

    "name the member that a row does not have" in {
      (the[JsonReaderException] thrownBy read[Address]("""{"f":[{"v":"street"}]}""")).getMessage should include(
        "Object is missing required member 'city'")
    }

    "refuse a cell of another type" in {
      a[JsonReaderException] should be thrownBy read[Cells](
        """{"f":[{"v":"one"},{"v":"2"},{"v":"1.5"},{"v":"true"},{"v":null},{"v":[]}]}""")
    }

    "write a row as a JSON object, with its fields in alphabetical order and without those that are not set" in {
      write(Cells(1, 9007199254740993L, BigDecimal("1.5"), flag = false, None, List(2, 3))) shouldEqual
      """{"big":"1.5","flag":false,"int":1,"long":"9007199254740993","numbers":[2,3]}"""
      write(Record(Some("Peter"), Seq(Address(Some("street1"), None)))) shouldEqual
      """{"addresses":[{"street":"street1"}],"name":"Peter"}"""
    }

  }
}

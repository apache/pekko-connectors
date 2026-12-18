/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * license agreements; and to You under the Apache License, version 2.0:
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * This file is part of the Apache Pekko project, which was derived from Akka.
 */

addSbtPlugin("com.github.sbt" % "sbt-jmh" % "0.4.9")
addSbtPlugin("com.github.sbt" % "sbt-dynver" % "5.2.0")
addSbtPlugin("net.bzzt" % "sbt-reproducible-builds" % "0.37")
addSbtPlugin("com.github.pjfanning" % "sbt-source-dist" % "0.2.0")
// sbt-pekko-build 0.5.0 depends on sbt-mima-plugin 1.2.x, which causes issues for this build,
// so exclude it and use the sbt-mima-plugin version declared below
addSbtPlugin(("com.github.pjfanning" % "sbt-pekko-build" % "0.5.0").excludeAll(
  ExclusionRule("com.typesafe", "sbt-mima-plugin")))
addSbtPlugin("com.github.sbt" % "sbt-license-report" % "1.10.0")
addSbtPlugin("com.lightbend.sbt" % "sbt-bill-of-materials" % "1.1.1")
// discipline
addSbtPlugin("com.github.sbt" % "sbt-header" % "5.11.0")
addSbtPlugin("org.scalameta" % "sbt-scalafmt" % "2.5.5")
addSbtPlugin("com.typesafe" % "sbt-mima-plugin" % "1.1.6")
addSbtPlugin("com.github.sbt" % "sbt-java-formatter" % "0.9.0")

// docs
addSbtPlugin("org.apache.pekko" % "pekko-sbt-paradox" % "1.0.1")
addSbtPlugin(("com.github.sbt" % "sbt-site-paradox" % "1.7.0").excludeAll(
  "com.lightbend.paradox", "sbt-paradox"))
addSbtPlugin("com.lightbend.paradox" % "sbt-paradox-dependencies" % "0.2.4")

addSbtPlugin("com.github.sbt" % "sbt-unidoc" % "0.6.1")
addSbtPlugin("com.thoughtworks.sbt-api-mappings" % "sbt-api-mappings" % "3.1.1")
// Pekko gRPC -- sync with PekkoGrpcBinaryVersion in Dependencies.scala
addSbtPlugin("org.apache.pekko" % "pekko-grpc-sbt-plugin" % "1.2.0")
// templating
addSbtPlugin("com.github.sbt" % "sbt-boilerplate" % "0.8.1")
// Run JUnit 5 tests with sbt (0.17.0 and above need JUnit 6 and Java 17)
addSbtPlugin("com.github.sbt.junit" % "sbt-jupiter-interface" % "0.16.0")

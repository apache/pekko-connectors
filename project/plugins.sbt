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
addSbtPlugin("com.github.pjfanning" % "sbt-pekko-build" % "0.6.0")
addSbtPlugin("com.github.sbt" % "sbt-license-report" % "1.10.0")
addSbtPlugin("com.lightbend.sbt" % "sbt-bill-of-materials" % "1.1.1")
// discipline
addSbtPlugin("com.github.sbt" % "sbt-header" % "5.11.0")
addSbtPlugin("org.scalameta" % "sbt-scalafmt" % "2.6.2")
addSbtPlugin("com.typesafe" % "sbt-mima-plugin" % "1.2.1")
addSbtPlugin("com.github.sbt" % "sbt-java-formatter" % "0.14.0")

// docs
addSbtPlugin("org.apache.pekko" % "pekko-sbt-paradox" % "2.0.0")
addSbtPlugin("com.github.sbt" % "sbt-site-paradox" % "1.8.0")
addSbtPlugin("com.lightbend.paradox" % "sbt-paradox-theme" % "0.11.1")
addSbtPlugin("com.lightbend.paradox" % "sbt-paradox" % "0.11.1")
addSbtPlugin("com.lightbend.paradox" % "sbt-paradox-dependencies" % "0.2.4")

addSbtPlugin("com.github.sbt" % "sbt-unidoc" % "0.6.1")
addSbtPlugin("com.thoughtworks.sbt-api-mappings" % "sbt-api-mappings" % "3.1.1")
// Pekko gRPC -- sync with PekkoGrpcBinaryVersion in Dependencies.scala
addSbtPlugin("org.apache.pekko" % "pekko-grpc-sbt-plugin" % "2.0.0")
// EXPERIMENTAL: force the final ScalaPB 1.0.0 and sbt-protoc 1.1.0 releases. pekko-grpc-sbt-plugin 2.0.0 was
// built with ScalaPB 1.0.0-alpha.6 and sbt-protoc 1.1.0-RC2. Sync with ScalaPBVersion in Dependencies.scala
addSbtPlugin("com.thesamet" % "sbt-protoc" % "1.1.0")
libraryDependencies += "com.thesamet.scalapb" %% "compilerplugin" % "1.0.0"
// the forced versions evict the ones pekko-grpc-sbt-plugin depends on
evictionErrorLevel := Level.Info
// templating
addSbtPlugin("com.github.sbt" % "sbt-boilerplate" % "0.8.1")
// Run JUnit 5 tests with sbt
addSbtPlugin("com.github.sbt.junit" % "sbt-jupiter-interface" % "0.20.0")

// https://eed3si9n.com/reducing-scaladoc-file-size-with-sbt-salad-days/
addSbtPlugin("com.eed3si9n" % "sbt-salad-days" % "0.2.0")

addSbtPlugin("ch.epfl.scala" % "sbt-scalafix" % "0.14.10")

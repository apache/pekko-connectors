/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * license agreements; and to You under the Apache License, version 2.0:
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * This file is part of the Apache Pekko project, which was derived from Akka.
 */

import sbt._
import sbt.Keys._
import sbt.plugins.JvmPlugin
import sbtheader._
import com.lightbend.paradox.projectinfo.ParadoxProjectInfoPluginKeys._
import com.typesafe.tools.mima.plugin.MimaKeys._
import org.mdedetrich.apache.sonatype.ApacheSonatypePlugin
import sbtdynver.DynVerPlugin
import sbtdynver.DynVerPlugin.autoImport.dynverSonatypeSnapshots
import com.github.sbt.JavaFormatterPlugin.autoImport.javafmtSortImports

object Common extends AutoPlugin {

  object autoImport {
    val fatalWarnings = settingKey[Boolean]("Warnings stop compilation with an error")
  }
  import autoImport._

  override def trigger = allRequirements

  override def requires = JvmPlugin && HeaderPlugin && ApacheSonatypePlugin && DynVerPlugin

  val isScala3 = Def.setting(scalaBinaryVersion.value == "3")
  val isScala3Next = Def.setting(scalaVersion.value == Dependencies.Scala3Next)
  val isScala38OrLater = Def.setting(CrossVersion.partialVersion(scalaVersion.value).exists {
    case (3, minor) if minor >= 8 => true
    case _                        => false
  })

  override def globalSettings = Seq(
    scmInfo := Some(ScmInfo(url("https://github.com/apache/pekko-connectors"),
      "git@github.com:apache/pekko-connectors.git")),
    developers += Developer("contributors",
      "Contributors",
      "dev@pekko.apache.org",
      url("https://github.com/apache/pekko-connectors/graphs/contributors")),
    description :=
      "Apache Pekko Connectors is a Reactive Enterprise Integration library for Java and Scala, based on Reactive Streams and Pekko.",
    fatalWarnings := true,
    mimaReportSignatureProblems := true,
    // Ignore unused keys which affect documentation
    excludeLintKeys ++= Set(scmInfo, projectInfoVersion, autoAPIMappings, mimaReportSignatureProblems))

  val packagesToSkip = "org.apache.pekko.pattern:" + // for some reason Scaladoc creates this
    "org.mongodb.scala:" + // this one is a mystery as well
    // excluding generated grpc classes, except the model ones (com.google.pubsub)
    "com.google.api:com.google.cloud:com.google.iam:com.google.logging:" +
    "com.google.longrunning:com.google.protobuf:com.google.rpc:com.google.type"

  override lazy val projectSettings = Dependencies.CommonSettings ++ Seq(
    projectInfoVersion := (if (isSnapshot.value) "snapshot" else version.value),
    crossVersion := CrossVersion.binary,
    crossScalaVersions := Dependencies.PublishedScalaVersions,
    scalaVersion := Dependencies.Scala213,
    scalacOptions ++= Seq(
      "-encoding",
      "UTF-8",
      "-feature",
      "-unchecked",
      "-deprecation",
      "-release:17"),
    scalacOptions ++= {
      if (isScala3.value) Seq(
        "-Wconf:msg=Implicit parameters should be provided with a `using` clause:s",
        "-Wconf:msg=is deprecated for wildcard arguments of types:s",
        "-Wconf:msg=The trailing ` _` for eta-expansion is unnecessary:s",
        "-Wconf:msg=with as a type operator has been deprecated:s",
        "-Wconf:msg=Unreachable case except for null:s",
        "-Wconf:msg=is no longer supported for vararg splices:s",
        "-Wconf:msg=is not declared infix:s",
        "-Wconf:msg=auto insertion will be deprecated:s",
        "-Wconf:msg=Ignoring \\[this\\] qualifier:s",
        "-Wconf:msg=trait App in package scala is deprecated:s",
        "-Wconf:msg=pattern binding uses refutable extractor:s") ++
      (if (isScala38OrLater.value) Seq("-Wconf:any:s")
       else Seq.empty) ++
      (if (scalaVersion.value.startsWith("3.3."))
         Seq("-Yfuture-lazy-vals", "-Wconf:msg=bad option.*-Yfuture-lazy-vals:s")
       else Seq.empty)
      else Seq(
        "-Xlint",
        "-Ywarn-dead-code",
        "-Wconf:cat=unused-nowarn:s",
        "-Wconf:msg=Prefer the Scala annotation over Java's `@Deprecated`:s")
    },
    dependencyOverrides ++= {
      if (isScala3.value) Seq("org.scala-lang" %% "scala3-library" % scalaVersion.value)
      else Seq.empty
    },
    Compile / doc / scalacOptions := scalacOptions.value ++ Seq(
      "-doc-title",
      "Apache Pekko Connectors",
      "-doc-version",
      version.value,
      "-sourcepath",
      (ThisBuild / baseDirectory).value.toString),
    Compile / doc / scalacOptions := scalacOptions.value,
    Compile / doc / scalacOptions ++=
      Seq(
        "-doc-source-url", {
          val branch = if (isSnapshot.value) "main" else s"v${version.value}"
          s"https://github.com/apache/pekko-connectors/tree/${branch}€{FILE_PATH_EXT}#L€{FILE_LINE}"
        },
        "-doc-canonical-base-url",
        "https://pekko.apache.org/api/pekko-connectors/current/"),
    Compile / doc / scalacOptions ++= {
      if (isScala3.value) {
        Seq("-skip-packages:" + packagesToSkip)
      } else {
        Seq("-skip-packages", packagesToSkip)
      }
    },
    Compile / doc / scalacOptions -= "-Werror",
    compile / javacOptions ++= Seq(
      "-Xlint:cast",
      "-Xlint:deprecation",
      "-Xlint:dep-ann",
      "-Xlint:empty",
      "-Xlint:fallthrough",
      "-Xlint:finally",
      "-Xlint:overloads",
      "-Xlint:overrides",
      "-Xlint:rawtypes",
      // project baseline is Java 17: "-Xlint:removal",
      "-Xlint:static",
      "-Xlint:try",
      "-Xlint:unchecked",
      "-Xlint:varargs"),
    compile / javacOptions := {
      val options = (compile / javacOptions).value
      if (isScala38OrLater.value) options.filterNot(_.startsWith("-Xlint")) ++ Seq("-nowarn", "-Xlint:none")
      else options
    },
    compile / javacOptions ++=
      (scalaVersion.value match {
        case Dependencies.Scala213 if insideCI.value && fatalWarnings.value && !Dependencies.CronBuild =>
          Seq("-Werror")
        case _ => Seq.empty[String]
      }),
    autoAPIMappings := true,
    apiURL := {
      val apiVersion = if (isSnapshot.value) "current" else version.value
      Some(url(s"https://pekko.apache.org/api/pekko-connectors/$apiVersion/"))
    },
    releaseNotesURL := {
      val v = version.value
      // Only final and milestone artifact versions have published release notes.
      if (!isSnapshot.value && v.matches("""[0-9]+\.[0-9]+\.[0-9]+(?:-M[0-9]+)?"""))
        Some(url(s"https://pekko.apache.org/docs/pekko-connectors/$v/release-notes/index.html"))
      else None
    },
    // SemanticDB must retain unused-import diagnostics for OrganizeImports.
    // Informational diagnostics also work when the normal build treats warnings as errors.
    scalacOptions ++= {
      if (!semanticdbEnabled.value) Nil
      else if (scalaBinaryVersion.value == "2.13")
        Seq("-Wunused:imports", "-Wconf:cat=unused-imports:i")
      else if (scalaBinaryVersion.value == "3")
        Seq("-Wunused:imports", "-Wconf:msg=unused import:i")
      else Nil
    },

    javafmtSortImports := false,
    // show full stack traces and test case durations
    Test / testOptions += Tests.Argument("-oDF"),
    // -a Show stack traces and exception class name for AssertionErrors.
    // -v Log "test run started" / "test started" / "test run finished" events on log level "info" instead of "debug".
    // -q Suppress stdout for successful tests.
    Test / testOptions += Tests.Argument(TestFrameworks.JUnit, "-a", "-v", "-q"),
    // By default scalatest futures time out in 150 ms, dilate that to 600ms.
    // This should not impact the total test time as we don't expect to hit this
    // timeout.
    Test / testOptions += Tests.Argument(TestFrameworks.ScalaTest, "-F", "4"))

  override lazy val buildSettings = Seq(
    dynverSonatypeSnapshots := true)
}

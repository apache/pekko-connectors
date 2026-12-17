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

package docs.javadsl;

import static org.hamcrest.CoreMatchers.hasItems;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.pekko.actor.ActorSystem;
import org.apache.pekko.stream.connectors.json.javadsl.JsonReader;
import org.apache.pekko.stream.connectors.testkit.javadsl.LogCapturingExtension;
import org.apache.pekko.stream.javadsl.*;
import org.apache.pekko.testkit.javadsl.TestKit;
import org.apache.pekko.util.ByteString;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(LogCapturingExtension.class)
public class JsonReaderUsageTest {

  private static ActorSystem system;

  @Test
  public void frameTheWholeResponseOrSelectEachNestedDocument() throws Exception {
    final ByteString response =
        ByteString.fromString(
            "{\"size\": 2, \"rows\": ["
                + "{\"id\": 1, \"doc\": {\"name\": \"first\"}},"
                + "{\"id\": 2, \"doc\": {\"name\": \"second\"}}]}");

    // #framing
    final CompletionStage<List<ByteString>> frames =
        Source.single(response).via(JsonFraming.objectScanner(1024)).runWith(Sink.seq(), system);
    // #framing

    // #usage
    final CompletionStage<List<ByteString>> documents =
        Source.single(response).via(JsonReader.select("$.rows[*].doc")).runWith(Sink.seq(), system);
    // #usage

    final ObjectMapper mapper =
        new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    final List<ByteString> framed = frames.toCompletableFuture().get(5, TimeUnit.SECONDS);
    assertEquals(1, framed.size());
    assertEquals(
        mapper.readTree(response.utf8String()), mapper.readTree(framed.get(0).utf8String()));
    final List<ByteString> selected = documents.toCompletableFuture().get(5, TimeUnit.SECONDS);
    assertEquals(2, selected.size());
    assertEquals(
        mapper.readTree("{\"name\":\"first\"}"), mapper.readTree(selected.get(0).utf8String()));
    assertEquals(
        mapper.readTree("{\"name\":\"second\"}"), mapper.readTree(selected.get(1).utf8String()));
  }

  @Test
  public void jsonParser() throws InterruptedException, ExecutionException, TimeoutException {
    final String firstDoc = "{\"name\":\"test1\"}";
    final String secondDoc = "{\"name\":\"test2\"}";
    final String thirdDoc = "{\"name\":\"test3\"}";

    final ByteString doc =
        ByteString.fromString(
            "{"
                + "\"size\": 3,"
                + "\"rows\": ["
                + "{\"id\": 1, \"doc\":"
                + firstDoc
                + "},"
                + "{\"id\": 2, \"doc\":"
                + secondDoc
                + "},"
                + "{\"id\": 3, \"doc\":"
                + thirdDoc
                + "}"
                + "]}");

    final CompletionStage<List<ByteString>> resultStage =
        Source.single(doc).via(JsonReader.select("$.rows[*].doc")).runWith(Sink.seq(), system);

    resultStage
        .thenAccept(
            (list) -> {
              assertThat(
                  list,
                  hasItems(
                      ByteString.fromString(firstDoc),
                      ByteString.fromString(secondDoc),
                      ByteString.fromString(thirdDoc)));
            })
        .toCompletableFuture()
        .get(5, TimeUnit.SECONDS);
  }

  @BeforeAll
  public static void setup() throws Exception {
    system = ActorSystem.create();
  }

  @AfterAll
  public static void teardown() throws Exception {
    TestKit.shutdownActorSystem(system);
  }
}

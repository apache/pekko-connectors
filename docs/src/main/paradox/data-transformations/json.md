<!--
  Licensed to the Apache Software Foundation (ASF) under one or more
  license agreements; and to You under the Apache License, version 2.0:

    https://www.apache.org/licenses/LICENSE-2.0

  This file is part of the Apache Pekko project, which was derived from Akka.
-->

# JSON

Do you need the whole response or just the documents inside it? In both examples, `response` is a
@apidoc[org.apache.pekko.util.ByteString] containing this JSON:

```json
{
  "size": 2,
  "rows": [
    {"id": 1, "doc": {"name": "first"}},
    {"id": 2, "doc": {"name": "second"}}
  ]
}
```

## JSON Framing

Use `JsonFraming.objectScanner` from Pekko Streams to find object boundaries. It does not validate JSON
or select fields. The response above fits within the 1024-byte limit in this example, so you get one
frame containing the entire object, including `size` and both rows.

Scala
: @@snip [snip](/json-streaming/src/test/scala/docs/scaladsl/JsonReaderTest.scala) { #framing }

Java
: @@snip [snip](/json-streaming/src/test/java/docs/javadsl/JsonReaderUsageTest.java) { #framing }

A top-level array of objects such as `[{"id": 1}, {"id": 2}]` produces one frame per object.
The scanner also handles sequences of objects, with or without commas between them.

See @apidoc[JsonFraming$] and the @extref:[Pekko Streams framing guide](pekko:stream/stream-io.html#using-framing-in-your-protocol).

## Streaming of nested structures

Use `JsonReader.select` from the JSON streaming connector to extract values by
[JsonPath](https://github.com/jsurfer/JsonSurfer#what-is-jsonpath):

- `$.rows[*]` selects both complete rows, including each row's `id`.
- `$.rows[*].doc` selects just the two documents: `{"name":"first"}` and `{"name":"second"}`, in that order.

The reader serializes each selected value to a `ByteString`. Do not rely on it preserving the original whitespace.

@@project-info{ projectId="json-streaming" }


### Artifacts

@@dependency [sbt,Maven,Gradle] {
  group=org.apache.pekko
  artifact=pekko-connectors-json-streaming_$scala.binary.version$
  version=$project.version$
  symbol2=PekkoVersion
  value2=$pekko.version$
  group2=org.apache.pekko
  artifact2=pekko-stream_$scala.binary.version$
  version2=PekkoVersion
}

The table below shows direct dependencies of this module and the second tab shows all libraries it depends on transitively.

@@dependencies { projectId="json-streaming" }


### Example

To process each document separately, apply the second path to the same `response`:

Scala
: @@snip [snip](/json-streaming/src/test/scala/docs/scaladsl/JsonReaderTest.scala) { #usage }

Java
: @@snip [snip](/json-streaming/src/test/java/docs/javadsl/JsonReaderUsageTest.java) { #usage }

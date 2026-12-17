<!--
  Licensed to the Apache Software Foundation (ASF) under one or more
  license agreements; and to You under the Apache License, version 2.0:

    https://www.apache.org/licenses/LICENSE-2.0

  This file is part of the Apache Pekko project, which was derived from Akka.
-->

# Release Notes

@@toc { depth=1 }

## Unreleased

### Elasticsearch and OpenSearch index names

Search and index-specific bulk requests now encode the index name as one URL path segment.
If you previously supplied a percent-encoded date-math expression such as `%3Clogs-%7Bnow%2Fd%7D%3E`,
pass `<logs-{now/d}>` instead. The connector encodes the slash as `%2F`. Keeping the old input sends
the percent signs literally (as `%25`) and does not select the date-math index. If your index name
actually contains a percent sign, keep it as written; for example, `logs%61` means the literal name,
not `logsa`.

@@@ index

* [2.0 Releases](releases-2.0.md)
* [1.3 Releases](releases-1.3.md)
* [1.2 Releases](releases-1.2.md)
* [1.1 Releases](releases-1.1.md)
* [1.0 Releases](releases-1.0.md)

@@@

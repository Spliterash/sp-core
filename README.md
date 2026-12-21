# sp-core

Kotlin/Spring Boot framework core. Version 2 is a rewrite on Spring Boot 4, Hibernate 7, Jackson 3 and Java 21 bytecode
(built on JDK 25), with a two-step build pipeline that derives the GraphQL error contract from the code.

[![Maven Central](https://img.shields.io/badge/maven--central-io.github.spliterash.spcore-lightgrey)](https://central.sonatype.com/namespace/io.github.spliterash)
[![License](https://img.shields.io/badge/license-Apache--2.0-blue)](LICENSE)

> Status: `0.1.0-SNAPSHOT`, not released yet. Badges are placeholders until the first release.

## What is here

| Module | State |
| --- | --- |
| `sp-core-annotations` | ready: API annotations, `ApiException` hierarchy, error naming |
| `sp-core-core` | ready: entities, events and subscriptions transport, outbox, audit, locks, Jackson 3 as Hibernate JSON mapper |
| `sp-core-ksp` | ready: KSP2 processor, step 1 of the pipeline |
| `sp-core-gradle-plugin` | ready: `io.github.spliterash.spcore` and `io.github.spliterash.spcore.application` |
| `sp-core-example` | ready: end-to-end example, not published |
| validation, security, graphql, state-machine, meta, templates, keycloak, persisted-queries, observability, test | ready, see [project layout](docs/project-layout.md) |

## Quick start

```bash
git clone https://github.com/Spliterash/sp-core.git && cd sp-core && git switch v2
./gradlew :sp-core-example:build
```

Read on in [docs/](docs/index.md). The API reference is generated with `./gradlew :dokkaGenerate` into `build/dokka/html`.

## License

[Apache License 2.0](LICENSE).

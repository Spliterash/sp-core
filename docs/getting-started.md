# Getting started

Requirements: a JDK 21 or newer in `JAVA_HOME` (bytecode is Java 21), Docker for the integration tests of `sp-core-core`.

## Build the example

```bash
git clone https://github.com/Spliterash/sp-core.git
cd sp-core
git switch v2
./gradlew :sp-core-example:build
```

The build compiles the example, runs `spCoreAssembleSchema`, and `spCoreVerifySchema` (part of `check`) compares the
result with the committed `sp-core-example/schema.graphqls`.

## See the schema and the manifest

```bash
./gradlew :sp-core-example:spCoreAssembleSchema
git diff --exit-code sp-core-example/schema.graphqls   # empty: the committed schema is current
cat sp-core-example/build/generated/sp-core/resources/META-INF/sp-core/manifest.json
jar tf sp-core-example/build/libs/sp-core-example-0.1.0-SNAPSHOT.jar | grep manifest.json
```

## Change an error and see the schema follow

1. In `sp-core-example/.../ChargeWallet.kt` throw another `DomainErrorException` subclass.
2. `./gradlew :sp-core-example:check` fails: `schema.graphqls is out of date`.
3. `./gradlew :sp-core-example:spCoreUpdateSchema` rewrites the file; commit it.

## Use in your own project

```kotlin
// build.gradle.kts of a module
plugins { id("io.github.spliterash.spcore") }

// build.gradle.kts of the application
plugins {
    id("org.springframework.boot")
    id("io.github.spliterash.spcore.application")
}
```

The plugins add Kotlin, the Spring and JPA compiler plugins, KSP, `sp-core-ksp` and `sp-core-annotations` of their own
version. Resolving them needs the artifacts published; until the first release use a composite build
(`includeBuild("sp-core")` in `pluginManagement` and in settings).

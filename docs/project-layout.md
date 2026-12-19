# Project layout

The repository has two Gradle builds that share one version catalog (`gradle/libs.versions.toml`) and one version
(`gradle.properties`).

```
sp-core/
  settings.gradle.kts          main build: 14 modules
  build.gradle.kts             aggregated Dokka
  build-logic/                 included build: convention plugins
  sp-core-gradle-plugin/       own build: the Gradle plugins (included via pluginManagement)
  sp-core-annotations/  sp-core-core/  sp-core-ksp/  sp-core-example/
  sp-core-validation/  -security/  -graphql/  -state-machine/  -meta/  -templates/  -keycloak/  -persisted-queries/  -observability/  -test/
  docs/
```

Together `./gradlew projects` and `./gradlew -p sp-core-gradle-plugin projects` list the 15 modules.

## Dependency direction

- `sp-core-annotations` has no dependency at all besides the Kotlin standard library: no Spring, no Hibernate, no Jackson, no other sp-core module.
- `sp-core-ksp` and `sp-core-gradle-plugin` never depend on runtime modules (`sp-core-core` and others). They are build tools.
- `sp-core-core` is the runtime foundation; the other runtime modules sit on top of it.
- `sp-core-example` consumes sp-core the way an application does: through the plugin, with `ksp` and `annotations` coordinates substituted by local projects (`build-logic/.../spcore.example.gradle.kts`).

## Build conventions (`build-logic`)

| Convention | Applies |
| --- | --- |
| `spcore.kotlin-library` | Kotlin JVM, Java 21 bytecode, Dokka, JUnit Platform, version pinning of Kotlin and KSP |
| `spcore.spring-library` | the above plus Spring/JPA compiler plugins and the Spring Boot BOM |
| `spcore.publish` | Maven Central publication, signing, POM |
| `spcore.docs` | root Dokka aggregation |
| `spcore.example` | local substitution of the processor and annotations |

## JDK

Gradle runs on the host JDK (25 here). Bytecode is Java 21: `options.release = 21`, `JvmTarget.JVM_21` and
`-Xjdk-release=21`, so APIs newer than 21 do not compile. Toolchains and Foojay are deliberately not used; every
version lives in the catalog.

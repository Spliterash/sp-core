# Publishing

| What | Where | How |
| --- | --- | --- |
| Libraries and the plugin artifacts | Maven Central (Central Portal) | `spcore.publish` convention, plugin `com.vanniktech.maven.publish` |
| Gradle plugin ids | Gradle Plugin Portal | `com.gradle.plugin-publish` in `sp-core-gradle-plugin` |

Coordinates: group `io.github.spliterash.spcore`, artifactId = module name, one version for everything
(`version` in `gradle.properties`). `sp-core-example` is not published. POM URL and SCM come from `spcore.repoUrl`.

## Credentials

Never in files. Use environment variables or `~/.gradle/gradle.properties`:

```bash
export ORG_GRADLE_PROJECT_mavenCentralUsername=...
export ORG_GRADLE_PROJECT_mavenCentralPassword=...
export ORG_GRADLE_PROJECT_signingInMemoryKey="$(gpg --armor --export-secret-keys <id>)"
export ORG_GRADLE_PROJECT_signingInMemoryKeyPassword=...
```

Without them `./gradlew publishToMavenCentral` fails on the missing `mavenCentralUsername` before anything is sent.

## Check locally

```bash
./gradlew publishToMavenLocal          # needs the signing key variables
./gradlew -p sp-core-gradle-plugin publishToMavenLocal
./gradlew :dokkaGenerate               # build/dokka/html/index.html
./gradlew -p sp-core-gradle-plugin publishPlugins --validate-only   # needs Plugin Portal keys and a non-SNAPSHOT version
```

Every module gets `.jar`, `-sources.jar`, `-javadoc.jar` (Dokka), `.pom`, `.module` and an `.asc` for each.

## Secrets check before a push

```bash
nix-shell -p gitleaks --run 'gitleaks git -v'
```

It must exit with 0. `*.gpg`, `*.asc`, `.env*` and `local.properties` are ignored by `.gitignore`.

## Release

1. Set a fixed `version` in `gradle.properties` (no `-SNAPSHOT`; the Plugin Portal rejects it).
2. `./gradlew publishToMavenCentral` and `./gradlew -p sp-core-gradle-plugin publishPlugins`.

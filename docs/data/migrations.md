# Schema and migrations

The schema is derived from the code and applied by Flyway. Nothing is written by hand except what the model cannot express.

## How it works

1. **The reference schema** is built into an empty PostgreSQL 17 from three sources, in this order: static SQL "before"
   (`pg_trgm`, `btree_gist`, the `history` schema), the DDL of the entity model (with the Hibernate settings of the
   application, the audit tables in `history` and `history.revinfo`), and static SQL "after" (`scheduled_tasks`, plus the
   project's own partial, GIN and `EXCLUDE` indexes). Every `history.*_aud` table gets an `(id, rev)` index.
2. **The migrated schema** is what Flyway produces from `db/migration`.
3. **`pg-schema-diff`** compares the two databases; the difference is the next migration, or a failed build.

Static SQL lives in `db/static/before/*.sql` and `db/static/after/*.sql` of the application (file name order); sp-core's
own is in `META-INF/sp-core/static`. Objects of the model that Hibernate cannot create belong there. `EXCLUDE`
constraints **only** there (see [ADR 0001](../adr/0001-pg-schema-diff.md)).

## Setting up

```kotlin
// file: sp-core-example/build.gradle.kts
spCore { migrations { basePackages.addAll("ru.spliterash.core.example", "ru.spliterash.core.statemachine", "ru.spliterash.core.templates") } }
```

`basePackages` are scanned for `@Entity` (add the packages of the sp-core modules whose entities the application uses: the journal of the state machines, the templates); `spCoreVerifyMigrations` is skipped until they are set. Optional: `directory` (default `src/main/resources/db/migration`),
`pgSchemaDiffBinary` (a local CLI instead of the pinned Docker image), `planArguments` (extra `pg-schema-diff plan`
arguments), `postgresImage` (default `postgres:17-alpine`). Docker is required.

## Day to day

| You did | You run |
| --- | --- |
| Changed an entity | `./gradlew :app:spCoreGenerateMigration --name=add_price` writes `V<n>__add_price.sql` |
| Nothing changed | the task says so and writes no file |
| Before the first production start | `./gradlew :app:spCoreGenerateMigration --baseline` rewrites `V1__init.sql` with the whole schema and deletes the other versions |
| In CI | `./gradlew check` runs `spCoreVerifyMigrations` |

A generated file is a plain Flyway script: read it before you commit. It keeps the plan's `statement_timeout` and
`lock_timeout` and resets them at the end. `CREATE SCHEMA` and `CREATE EXTENSION` are written with `IF NOT EXISTS`,
because Flyway creates the application schemas (`public`, `history`) before `V1`.

`spCoreVerifyMigrations` fails with the SQL of the missing changes when someone changes an entity and forgets the migration.
`flyway_schema_history` is never part of the comparison. `EXCLUDE` constraints are compared through
`pg_constraint` (`contype = 'x'`).

## At application start

Flyway runs first (`spring.flyway.schemas=public,history`), then Hibernate validates the model against the result
(`ddl-auto=validate`). A missing column stops the start with its table and column. After the first production start a
migration is **never edited**: the checksum check stops the start.

## Limits worth knowing

* A changed definition of an existing `EXCLUDE` constraint is not planned automatically: the task fails and prints both
  definitions; write that migration by hand.
* Strings are `text`, so enum checks never hit the `varchar` + `CHECK` plan-validation problem of the ADR; if an
  application maps an enum to `varchar(n)`, add `--disable-plan-validation` to `planArguments`.
* The first Docker build of `pg-schema-diff` downloads Go modules (about 30 s).

# ADR 0001: pg-schema-diff generates and verifies migrations

Status: accepted (proof of concept green). Change: `sp-core-data`, group 1.

## Context

Migrations are derived from the code: the reference schema is built from Hibernate DDL plus static SQL, the migrated
schema is what Flyway produced, and a diff tool turns the difference into the next `V<n>__<name>.sql`
(`spCoreGenerateMigration`) or fails the build (`spCoreVerifyMigrations`). Atlas is replaced by
[`pg-schema-diff`](https://github.com/stripe/pg-schema-diff) because it compares two live PostgreSQL databases
(same catalog normalisation on both sides) and has no licensing strings attached.

## Decision

* Pin **pg-schema-diff v1.0.10**, built from source in a multi-stage image
  (`sp-core-gradle-plugin/src/main/resources/pg-schema-diff/Dockerfile`: `golang:1.25-alpine` -> `alpine:3.22`, the
  version is a build argument). `spCore.migrations.pgSchemaDiffBinary` can point to a local CLI instead.
* Compare **database against database**: `plan --from-dsn <migrated> --to-dsn <reference> --temp-db-dsn <scratch>
  --include-schema public --include-schema history --no-concurrent-index-ops`. Flyway runs a migration in one
  transaction, where `CREATE INDEX CONCURRENTLY` is impossible. Statement and lock timeouts of the plan are kept.
* Exclusion constraints get a **catalog-based repair** (below).

## What the proof of concept showed

Fixture: `sp-core-gradle-plugin/src/test/resources/poc/schema.sql` (two schemas, quoted names, `jsonb` with default,
`text[]`/`varchar[]`, enum `CHECK`, sequences in both schemas, `scheduled_tasks`, `pg_trgm`/`btree_gist`, partial
unique index, GIN `gin_trgm_ops`, `EXCLUDE USING gist`). Tests: `PgSchemaDiffPocTest` (7 tests, PostgreSQL 17).

| Object / case | Result |
| --- | --- |
| Identical schemas | empty plan, exit 0 |
| New column, new partial unique index, changed `jsonb` default, new column in `history` | planned as `ADD COLUMN`, `CREATE UNIQUE INDEX ... WHERE`, `SET DEFAULT`; after applying the plan the next plan is empty |
| `GRANT` / `REVOKE` | never emitted |
| Empty database -> full schema (baseline) | `CREATE SCHEMA "history"`, `CREATE EXTENSION` for `pg_trgm` / `btree_gist`, tables, sequences, indexes; applying it converges |
| `CREATE INDEX CONCURRENTLY` | only without `--no-concurrent-index-ops`, which we always pass |
| **`EXCLUDE USING gist`** | **not supported as a constraint** (see below) |
| **`varchar(255)` column with an `IN (...)` `CHECK`** | plan validation fails (`validating plan failed. diff detected: DROP/ADD CONSTRAINT ..._check`) **even when both databases are identical**; the same column as `text` is fine |

### Exclusion constraints (design D8, fallback implemented)

pg-schema-diff sees only the *backing index* of an `EXCLUDE` constraint:

* a constraint that exists only in the reference becomes `CREATE INDEX name ON t USING gist (...)` - a plain index, not
  an exclusion, so the migration silently weakens the schema;
* a constraint that exists only in the migrated schema becomes `DROP INDEX "s"."name"`, which PostgreSQL rejects
  because a constraint needs the index (the test applies the raw plan and expects the failure);
* when both sides have the constraint the diff is empty (the index is identical).

Handling (`ExclusionConstraints`, used by both Gradle tasks):

1. `EXCLUDE` constraints are declared **only in static SQL** (`db/static/after`), never in the entity model.
2. Both databases are read with `pg_constraint WHERE contype = 'x'` + `pg_get_constraintdef`.
3. In the plan, `CREATE INDEX <constraint name>` is rewritten to `ALTER TABLE ... ADD CONSTRAINT ... EXCLUDE ...` and
   `DROP INDEX <constraint name>` to `ALTER TABLE ... DROP CONSTRAINT ...`. Baseline generation therefore works too.
4. A constraint with the same name but a different definition is **not** planned automatically (pg-schema-diff would
   emit index renames); the task fails and prints both definitions, the migration is written by hand.
5. `spCoreVerifyMigrations` fails on any remaining difference of `pg_get_constraintdef` for `contype = 'x'`.

### The `varchar` + `CHECK` finding

Strings in sp-core are `text` (`TextPostgreSQLDialect`), so Hibernate enum checks land on `text` columns, which
validate. If an application maps an enum to `varchar(n)` with a check, add `--disable-plan-validation` to the diff
arguments (the PoC test shows the empty plan this gives); the extra flags are available as
`spCore { migrations { planArguments } }`.

## Consequences

* Docker is required for generation and verification; the tasks fail with a clear message when it is not reachable.
* pg-schema-diff is pre-1.x-style young software: the version is pinned and the PoC fixture is the regression test for
  every bump.
* The first build of the image downloads the Go modules (about 30 s); afterwards Docker caches the layers.

## Evidence

`./gradlew -p sp-core-gradle-plugin test --tests '*PgSchemaDiffPocTest*'` - 7 tests green.

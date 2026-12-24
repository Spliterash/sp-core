# Testing an sp-core application

`sp-core-test` gives an application one annotation, `@SpCoreTest`:

- the Spring context runs on **PostgreSQL 17** in a Testcontainers container that is started once per JVM; every context gets
  a database of its own inside it, so the Flyway migrations of the application are applied as in production;
- the profile is `test`, the web environment is `RANDOM_PORT` (pass `webEnvironment = NONE` for an application without a web layer);
- the application `Clock` is a `MutableClock` the test moves by hand (`clock.advance(Duration.ofHours(2))`);
- the background scheduler is paused: tasks run only when the test calls `ScheduledTasks.runDue()`;
- before every test the tables of `public` and `history` are emptied (`TRUNCATE … RESTART IDENTITY CASCADE`, Flyway's own
  table stays), the clock is set back and every `SpCoreSeed` bean runs again, so the rows the application creates at startup
  (template settings, for example) are there.

## Running the scheduled tasks

Outbox tasks, state timers and scheduled operations are all `db-scheduler` tasks. `runDue` runs, in the thread of the test, every
task that is due by the test clock, and then the tasks they queued, until nothing is due. A chain that never ends fails the
test with the names of the tasks (`maxIterations`, 100 by default). A task that failed rethrows its exception from `runDue`.

```kotlin
// include: sp-core-test/src/test/kotlin/ru/spliterash/core/test/ScheduledTasksTest.kt#run-due
        tx.executeWithoutResult { outbox.afterCommit(chain, "start") { Link(3) } }

        tasks.runDue() // runs the task and the tasks it queued, until nothing is due

        assertThat(chain.seen).containsExactly(3, 2, 1, 0)
```

## Calling GraphQL

`GraphQlHarness` (a bean of the context) executes a document without HTTP as an anonymous caller or as an account with roles:
`harness.asAnonymous()`, `harness.asAccount(id, listOf("admin"))`. A mutation answers with a union; `expectMember<T>()` checks the
`__typename` and fails with the typename, `code` and `message` that came instead, so a conflict is read from the failure at once:

```kotlin
// include: sp-core-test/src/test/kotlin/ru/spliterash/core/test/SqlAndMemberTest.kt#expect-member
        assertThatThrownBy { conflict.expectMember<TemplateApplied>() }
            .isInstanceOf(AssertionError::class.java)
            .hasMessageContaining("VersionConflict")
            .hasMessageContaining("VERSION_CONFLICT")
```

`harness.subscribe(document)` opens a subscription and returns its events as a `Flux<GraphQlResult>`.

## Counting SQL

`measureSql { … }` returns the result and the statements Hibernate sent, split into `reads` and `writes`; `assertSql(n) { … }` fails
unless exactly `n` statements were sent. A loading plan is a contract: a list of 50 entities with a meta field costs the same as a list of 5.

```kotlin
// include: sp-core-test/src/test/kotlin/ru/spliterash/core/test/SqlAndMemberTest.kt#measure-sql
        val measure = measureSql {
            tx.executeWithoutResult {
                em.createQuery("select n from Note n", Note::class.java).resultList
                em.persist(Note().also { it.title = "counted" })
                em.flush()
            }
        }
        assertThat(measure.reads).isEqualTo(1)
        assertThat(measure.writes).isEqualTo(1)
```

## Seeds

A module that owns rows the application needs after startup implements `SpCoreSeed` as a bean (`seed()` must be idempotent). The
application calls it at startup, and `@SpCoreTest` calls it again after each cleaning.

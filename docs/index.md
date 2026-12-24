# sp-core documentation

| Page | What it covers | State |
| --- | --- | --- |
| [Getting started](getting-started.md) | build the example, see the generated schema | ready |
| [Project layout](project-layout.md) | modules, dependency direction, build conventions | ready |
| [Build pipeline](build-pipeline.md) | KSP step, `spCoreAssembleSchema`, call-graph rules, manifest | ready |
| [Errors](errors.md) | `ApiException` hierarchy, type names, codes, unions | ready |
| [API: entities](api/entities.md) | `@Api`, inputs, generated classes, polymorphic JSON | ready |
| [API: schema](api/schema.md) | generated `schema.graphqls`, manifest, fat jar | ready |
| [API: mutations](api/mutations.md) | CRUD, versions, hooks, actions, access | ready |
| [API: validation](api/validation.md) | rules, constraint translation, `HasReferences`, JSON references | ready |
| [API: querying](api/querying.md) | filters, order, keyset and offset pages | ready |
| [API: loading plan](api/loading.md) | statement counts, batch loaders (DataLoader, `@BatchMapping`, N+1), limits, introspection | ready |
| [API: admin operations](api/admin-operations.md) | global search, bulk update, scheduled operations | ready |
| [Data: entities](data/entities.md), [queries](data/queries.md), [concurrency](data/concurrency.md) | base class, Criteria helpers, locks, counters, upserts, retries | ready |
| [Data: events](data/events.md) | synchronous events, subscriptions, Redis between instances | ready |
| [Data: outbox](data/outbox.md), [audit](data/audit.md) | tasks after the commit, history and restoring | ready |
| [Data: migrations](data/migrations.md), [read replica](data/read-replica.md) | generated Flyway migrations, routing of reads | ready |
| [Permissions](security/permissions.md) | catalog, roles, conditions, closed fields, Keycloak, `app.insecure` | ready |
| [Testing](testing.md) | `@SpCoreTest`, clock, scheduled tasks, GraphQL client, SQL counter | ready |
| [Persisted queries](persisted-queries.md) | hash instead of text, strict mode, folder and database stores | ready |
| [State machines](state-machines.md) | transition table, timers, journal, startup checks, metrics | ready |
| [Meta](meta.md) | typed optional extensions of an entity: schema, mutations, closed meta, deletion | ready |
| [Templates](templates.md) | entities made from parameters: instances, settings, overrides, plan and apply | ready |
| [Observability](observability.md) | service port, metrics, traces, ECS logs and their defaults | ready |
| [Publishing](publishing.md) | Maven Central, Plugin Portal, secrets check | ready |

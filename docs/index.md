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
| [API: loading plan](api/loading.md) | statement counts, limits, introspection | ready |
| [API: admin operations](api/admin-operations.md) | global search, bulk update, scheduled operations | ready |
| [Permissions](security/permissions.md) | catalog, roles, conditions, closed fields, Keycloak, `app.insecure` | ready |
| [Publishing](publishing.md) | Maven Central, Plugin Portal, secrets check | ready |

## Planned sections

| Section | Implemented by |
| --- | --- |
| Entities and base classes | *planned*, change `sp-core-data` |
| CRUD and input mapping | *planned*, change `sp-core-data` |
| State machines | *planned*, change `sp-core-state-machine` |
| Database migrations | *planned*, change `sp-core-migrations` |

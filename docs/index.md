# sp-core documentation

| Page | What it covers | State |
| --- | --- | --- |
| [Getting started](getting-started.md) | build the example, see the generated schema | ready |
| [Project layout](project-layout.md) | modules, dependency direction, build conventions | ready |
| [Build pipeline](build-pipeline.md) | KSP step, `spCoreAssembleSchema`, call-graph rules, manifest | ready |
| [Errors](errors.md) | `ApiException` hierarchy, type names, codes, unions | ready |
| [Publishing](publishing.md) | Maven Central, Plugin Portal, secrets check | ready |

## Planned sections

| Section | Implemented by |
| --- | --- |
| Entities and base classes | *planned*, change `sp-core-data` |
| CRUD and input mapping | *planned*, change `sp-core-data` |
| API runtime: unions and error mapping in GraphQL | *planned*, change `sp-core-api` |
| Permissions and roles | *planned*, change `sp-core-security` |
| Filters, sorting, relations | *planned*, change `sp-core-graphql` |
| State machines | *planned*, change `sp-core-state-machine` |
| Database migrations | *planned*, change `sp-core-migrations` |

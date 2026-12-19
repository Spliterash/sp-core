# Build pipeline

The GraphQL error contract is derived from code, in two steps.

1. **KSP** (`sp-core-ksp`): the processor writes `META-INF/sp-core/index/<module>.json` for every module that applies
   `io.github.spliterash.spcore`. The index lists the annotated declarations. It never reads KDoc.
2. **`spCoreAssembleSchema`** (`io.github.spliterash.spcore.application`): reads classes and index files of the application and
   of the sp-core artifacts, walks the bytecode call graph from every entry point, and writes
   `META-INF/sp-core/schema.graphqls` and `META-INF/sp-core/manifest.json` into the resources of the application.

Tasks of the application plugin:

| Task | What it does |
| --- | --- |
| `spCoreAssembleSchema` | the analysis above; cacheable, second run is `UP-TO-DATE` (`AssembleSchemaFunctionalTest`) |
| `spCoreUpdateSchema` | copies the assembled schema to `schema.graphqls` next to the build script |
| `spCoreVerifySchema` | fails `check` when `schema.graphqls` is stale, with the hint `./gradlew spCoreUpdateSchema` (`VerifySchemaFunctionalTest`) |

A module that uses sp-core annotations without the plugin has no index and fails the assembly with the module path and the
plugin id (`MissingIndexFunctionalTest`).

## Scope

Only the project classes and artifacts of group `io.github.spliterash.spcore` are analysed; classes of third-party jars are
not (`ClassScopeTest`).

## Entry points

`@MutationMapping` (by `name`, `value` or the method name), `@SchemaMapping(typeName = "Mutation")` and `@Action` (`EntryPointsTest`).
Every `Mutation` field of the schema needs a handler: `Mutation.refund has no handler` (`MutationHandlerTest`).

## Throw rules

| Construct | Rule | Test |
| --- | --- | --- |
| `throw` of a `NEW C` where C extends `ApiException` | the error `C` | `ThrowRulesTest` |
| rethrow of a caught value | what the handler caught | `CatchRulesTest` |
| other value of a concrete API type `T` | `T` and its concrete subclasses in scope | `ThrowRulesTest` |
| other value of an abstract API type | **build error** with `File.kt:line` and the call chain | `ThrowRulesTest` |
| other value typed `Throwable`, `Exception`, `RuntimeException` | warning "opaque throw", no errors | `ThrowRulesTest` |
| non-API exception | ignored | `ThrowRulesTest` |

## Call edges

Static and special calls, class hierarchy analysis for virtual and interface calls, `LambdaMetafactory` lambdas, anonymous
and synthetic classes (including `suspend` continuations), inline functions from other modules, and
`publishEvent(e)` to every `@EventListener` accepting the event (`CallEdgesTest`). Calls outside the scope are leaves.
Mutual recursion converges through strongly connected components (`RecursionTest`).

## try/catch

A handler whose type matches removes the error from the method's output; `finally` catches nothing;
`catch (e: ApiException) { throw e }` keeps the original types; `runCatching { }.getOrThrow()` gives a warning
(`CatchRulesTest`).

## Names

Exception class → GraphQL type → code, for example `NoMoneyException → NoMoney → NO_MONEY` (`ErrorNamingTest`). Two classes
with the same type name fail the build and both FQNs are in the message.

## Schema

Fragments `graphql/**/*.graphqls` of the application and of sp-core artifacts are merged; a duplicate definition is an
error (`FragmentMergeTest`). Every mutation result becomes `union <Field>Result`: the success type first, errors
alphabetically; a scalar result is rejected (`UnionRewriteTest`). The schema is validated with
`UnExecutableSchemaGenerator` (`SchemaValidationTest`) and printed deterministically (`DeterministicPrintTest`).

## Manifest

`manifest.json` lists every entry point with its errors and every error with its class and category
(`ManifestWriterTest`). Example: [`sp-core-example` output](../sp-core-example/schema.graphqls).

## Warnings

Opaque throws and `runCatching` are logged as `sp-core: …` warnings and never fail the build.

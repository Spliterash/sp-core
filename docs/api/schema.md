# Schema

`schema.graphqls` of an application is **generated** and committed to git.

```
./gradlew spCoreAssembleSchema     # build/generated/sp-core/resources/META-INF/sp-core/{schema.graphqls,manifest.json}
./gradlew spCoreVerifySchema       # part of check: the committed file must equal the generated one
./gradlew spCoreUpdateSchema       # rewrites the committed file
```

The task runs after `compileKotlin`: KSP model → generated SDL fragment → merge with hand-written fragments → call-graph
inference of the result unions → deterministic print sorted by name. The same input gives the same bytes; a change of KDoc
changes nothing; a stale committed file fails `check` with a diff and the hint to run `spCoreUpdateSchema`.

## Names

A collision of GraphQL names between modules (two entities with the same `@Api(name)`, an entity and a handwritten type) fails the
build and names both classes.

## Directives

`@input(required)`, `@ref(type)`, `@searchable(fields)` and `@restricted` describe the model in the schema itself. They are declared in the
generated fragment; the runtime does not need them (the manifest has the same facts).

## The manifest and the fat jar

`META-INF/sp-core/manifest.json` is written next to the schema: operations with their result members, entities, the
database constraint catalog, references and connections. The runtime reads it once at startup through the class loader (no
classpath scanning), also from `BOOT-INF/classes` of a Spring Boot fat jar — `BootJarTest` starts the real jar of the example on
migrated PostgreSQL and checks the loaded schema.

## Not in this version

The Kotlin-metadata reader of handwritten `@SchemaMapping`/`@BatchMapping`/`@QueryMapping`/`@MutationMapping` methods and the
`SchemaDirectiveContributor` SPI are not implemented; custom queries and mappings are only supported through the
generated model.

## Handwritten fields and directives

- A `@SchemaMapping`, `@BatchMapping`, `@QueryMapping`, `@MutationMapping` or `@SubscriptionMapping` method that no `.graphqls` fragment declares is added to the schema by the build; `Flux`/`Publisher` of a subscription are unwrapped, and the signature of a `@SubscriptionMapping` handler replaces the argument-less field that `@ApiSubscription` generates. Types and nullability come from the Kotlin signature (`Foo?` is nullable, `List<Foo>` is `[Foo!]`, `Mono`/`CompletableFuture`/`Optional` are unwrapped); only `@Argument` parameters become arguments. A field declared in a fragment wins.
- A module adds its own directives with a `ru.spliterash.core.ksp.SchemaDirectiveContributor` (ServiceLoader, on the `ksp` configuration): it returns directive definitions and where they apply (`Type`, `Type.field`, `Type.field(arg)`). The built-in `@input`, `@ref`, `@searchable` and `@restricted` are generated the same way.
- `build/sp-core/error-inference.txt` shows, for every operation, the errors it can return and the call chain that leads to each throw. A call with more than 8 possible targets is listed under `wide calls` and warned about.
- To-one reference fields of an entity are nullable in the output: a row whose target the caller may not read is `FORBIDDEN` for that field only.

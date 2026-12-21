# Mutations

For every enabled mutation the processor generates a field with a result union (see [errors](../errors.md)).

```graphql
updateProductCategory(id: ID!, expectedVersion: Int, input: UpdateProductCategoryInput!): UpdateProductCategoryResult!
union UpdateProductCategoryResult = ProductCategory | NotFound | VersionConflict | ValidationFailed
```

## Arguments

Every mutation takes **no arguments or one `input: <SomeInput>!`**; the build refuses any other signature (`SchemaAssembler`,
`MutationArgumentsTest`). The only exception is `update*`, which also addresses the record: `update<E>(id: ID!, expectedVersion: Int, input: Update<E>Input!)`
and `update<Meta>(<holder>Id: ID!, expectedVersion: Int, input: Update<Meta>Input!)`.

| Mutation | Argument |
| --- | --- |
| `create<E>` | `input: Create<E>Input!` |
| `delete<E>` | `input: Delete<E>Input! { id: ID!, expectedVersion: Int }`, one input type per entity |
| `bulkUpdate<E>` | `input: BulkUpdate<E>Input! { items: [BulkItemInput!]!, patch: Update<E>Input! }` |
| `bulkRevert<E>ToTemplate` | `input: { items: [BulkItemInput!]!, fields: [String!] }` |
| `attach<Meta>` / `detach<Meta>` | flat `input: { <holder>Id: ID!, <fields of the meta> }` / `input: { <holder>Id: ID!, expectedVersion: Int }` |

## Transaction

The runtime wraps the whole mutation in one `MutationTransaction.run`: decode → load → version check → authorize → apply →
rules → hooks → flush. A union error rolls the transaction back, a database violation at flush is translated to a union member
(see [validation](validation.md)). Generated classes carry no `@Transactional`.

## Versions

`expectedVersion` is optional everywhere: when supplied, it is compared with the version of the loaded row, and a mismatch is `VersionConflict { currentVersion, current }`
without changing anything (the current record is read from the primary after the rollback). When omitted, the check is skipped while the optimistic `@Version` lock still guards concurrent writes at flush (`ConstraintsTest` runs two parallel updates).

## Hooks

```kotlin
@Component
class CatalogProductHooks : CrudHooks<CatalogProduct, CatalogProductSnapshot> {
    override fun beforeCreate(entity: CatalogProduct) = check(entity)
    override fun beforeUpdate(entity: CatalogProduct, before: CatalogProductSnapshot) = check(entity)

    private fun check(entity: CatalogProduct) {
        if (entity.category.name == "frozen") throw CategoryFrozenException(entity.category.name)
    }
}
```

The generated code calls the hook directly, so the analysis sees what it throws: `CategoryFrozen` appears in the unions of
the product mutations and in no other entity's.

## Virtual input fields (`@ApiExtra`) and typed lifecycle hooks

To add non-persistent fields to a generated `Create<E>Input`, `Update<E>Input` or `Delete<E>Input` (for example a flag
that triggers a business process on update, or a `reason` on delete), annotate a Kotlin `data class` with
`@ApiExtra(Entity::class, mutations = [ApiMutation.UPDATE])`:

```kotlin
@ApiExtra(ProductCategory::class, mutations = [ApiMutation.UPDATE])
data class ProductCategoryUpdateExtra(
    val bumpPosition: Boolean = false,
    @Restricted(Restrict.WRITE)
    val forceUpperCase: Boolean = false,
)
```

Non-null properties without a default value are required in GraphQL; nullable or defaulted properties are optional.
Properties annotated with `@Restricted` require `Entity.fields.<name>.write` whenever the client sends them.

For full lifecycle control with the decoded typed input (`Patch` fields plus `input.extra`), implement
`CreateHooks<E, Create<E>Input>`, `UpdateHooks<E, <E>Snapshot, Update<E>Input>` (`beforeLoadUpdate`,
`beforeApplyUpdate`, `beforeUpdate`, `afterUpdate`), or `DeleteHooks<E, Delete<E>Input>` (`beforeLoadDelete`,
`beforeDelete`, `afterDelete`). All hooks run inside the mutation transaction and participate in ASM error analysis.

## Actions

`@Action` on a function of `EntityActions<X>` gives `<name>X(input: <Name>XInput!)` with `input { id: ID!, expectedVersion: Int, ...parameters }`:
load, version, right `X.<name>`, the call. Without the right the answer is `FORBIDDEN` and the function is not called. When the only parameter is
named `input` and is a non-null data class, its fields are put next to `id` (no `input: { input: … }`). A function of `GlobalActions` becomes a
mutation without an id: no parameters give no arguments, a single non-null data class parameter `input` is the argument itself, any other parameters
become the fields of `<Name>Input`. `Unit` returns `BooleanValue`, a scalar `<Scalar>Value { value }`, an entity the entity.

## Actions without the mutation transaction

`@Action(transactional = false)` on a function of `GlobalActions` runs it with no transaction open (the call happens in `Propagation.NEVER` conditions): for an
operation that must call an external service between two committed steps (a payment provider). The action opens its own short transactions
(`TransactionTemplate`); the runtime does not translate version conflicts for it and does not flush after it. An entity action is always transactional.

## Access

`AccessPolicy` (sp-core-security) is the extension point: `read`, `allows(entity, operation, record)`, `allowsAction`, `field`. The default is
`AllowAll`; `ConfigurablePolicy` in sp-core-test takes rights away per test. The real policy comes with the security module.

Examples: `CrudTest`, `MutationsTest`, `PolicyTest` in `sp-core-example`.

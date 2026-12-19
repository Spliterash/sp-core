# Mutations

For every enabled mutation the processor generates a field with a result union (see [errors](../errors.md)).

```graphql
updateProductCategory(id: ID!, expectedVersion: Int!, input: UpdateProductCategoryInput!): UpdateProductCategoryResult!
union UpdateProductCategoryResult = ProductCategory | NotFound | VersionConflict | ValidationFailed
```

## Transaction

The runtime wraps the whole mutation in one `MutationTransaction.run`: decode → load → version check → authorize → apply →
rules → hooks → flush. A union error rolls the transaction back, a database violation at flush is translated to a union member
(see [validation](validation.md)). Generated classes carry no `@Transactional`.

## Versions

`expectedVersion` is compared with the version of the loaded row. A mismatch is `VersionConflict { currentVersion, current }`
without changing anything; the current record is read from the primary after the rollback. A race between two writers that
passes the check is caught by the optimistic lock at flush and reported the same way (`ConstraintsTest` runs two parallel updates).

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

## Actions

`@Action` on a function of `EntityActions<X>` gives `<name>X(id, expectedVersion, ...)`: load, version, right `X.<name>`, the
call. Without the right the answer is `FORBIDDEN` and the function is not called. A function of `GlobalActions` becomes a
mutation without an id. `Unit` returns `BooleanValue`, a scalar `<Scalar>Value { value }`, an entity the entity.

## Actions without the mutation transaction

`@Action(transactional = false)` on a function of `GlobalActions` runs it with no transaction open (the call happens in `Propagation.NEVER` conditions): for an
operation that must call an external service between two committed steps (a payment provider). The action opens its own short transactions
(`TransactionTemplate`); the runtime does not translate version conflicts for it and does not flush after it. An entity action is always transactional.

## Access

`AccessPolicy` (sp-core-security) is the extension point: `read`, `allows(entity, operation, record)`, `allowsAction`, `field`. The default is
`AllowAll`; `ConfigurablePolicy` in sp-core-test takes rights away per test. The real policy comes with the security module.

Examples: `CrudTest`, `MutationsTest`, `PolicyTest` in `sp-core-example`.

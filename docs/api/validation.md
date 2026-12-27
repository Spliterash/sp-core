# Validation and references

Three layers, one answer: `ValidationFailed { violations { path code message } }` with every violation found.

1. **Decoder** — absent field, explicit `null` for a required field (`notNull`), wrong shape; the path is the input path.
2. **Rules** — Yavi, typed by the metamodel:

```kotlin
@Component
class CatalogProductRules : Rules<CatalogProduct>({
    text(CatalogProductPaths.title) { it.notBlank().lessThanOrEqual(200) }
    int(CatalogProductPaths.price) { it.greaterThanOrEqual(0) }
})
```

3. **The database** — the constraints are the last word. A violation at flush is translated by the constraint catalog of the
   manifest (`pg_constraint` names): unique (`23505`) and exclusion (`23P01`) → `unique` on the columns' fields, foreign key
   (`23503`, "not present") → the reference field, check (`23514`) → its field. An unknown constraint name stays an
   `INTERNAL_ERROR`.

A foreign key violated by a **delete** is `HasReferences { references { type field count ids } }`: after the rollback the groups
are counted in a separate `readOnly` transaction, so the aborted transaction (`25P02`) is never touched. The union has
`HasReferences` only for entities with incoming foreign keys or `@EntityReference` links.

## References inside JSON

```kotlin
data class PackContent(@EntityReference(RewardPack::class, acyclic = true) val packId: UUID) : ProductContent
```

* the output type also gives the record itself next to its id, `pack { name }` for `packId` and a list for `packIds`, with the read right
  of that record; the field is left out when the class already has a property of that name;
* on write every referenced record must exist (`reference.notFound` with the JSON path) and is locked `FOR SHARE` until commit,
  so a concurrent delete of the target waits;
* on delete of the target a `jsonExists` query finds the owners and answers `HasReferences` with the owner type and the JSON field;
* `acyclic = true` forbids a path that leads back to the owner (`reference.cycle`);
* a JSON type may contain itself (a tree of conditions): the ids are checked and found at any depth;
* a `UUID` in the JSON of an `@Input` property without `@EntityReference` fails the build.

Examples: `MutationsTest`, `ConstraintsTest`.

## Constraint catalog and where a record is used

- `ConstraintCatalogVerifier.problems()` compares the manifest with `pg_constraint`/`pg_index` and lists database constraints the catalog does not know and catalog entries the database lacks; call it from an integration test. A violated constraint that is not in the catalog is logged at ERROR and is `INTERNAL_ERROR`.
- A violation names every field the constraint covers; `23514` has the code `check.<name>`, an exclusion `exclusion`.
- `whereUsed(type: EntityType!, id: ID!, offset: Int, limit: Int)` lists the foreign keys and JSON references to a record: `count` is of all of them, `ids` are the page (50 by default). It needs the read right on the target; owner types the caller may not `list` are left out, `ids` are given only for those readable without a condition.

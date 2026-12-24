# Concurrent access

Optimistic versions are the default; everything else is chosen on purpose.

| Situation | Tool | What the caller sees |
| --- | --- | --- |
| Mutation from a client | `MutationTransaction.run { }` + `expectVersion` | `VersionConflict(type, id, currentVersion)` |
| Payments, balances, ledgers, critical issuing | `entityManager.find(type, id, PESSIMISTIC_WRITE)` | `55P03` after the `lock_timeout` of the connection |
| "Only once" gate, idempotent write | `Upserts.insertIfAbsent` / `Upserts.upsert` | `true` inserted, `false` already there |
| Many hot counters, some rows missing | `Upserts.insertOrAdd` | nothing: one `INSERT ... ON CONFLICT DO UPDATE` per batch |

## Client mutations

```kotlin
// file: sp-core-example/src/main/kotlin/ru/spliterash/core/example/data/RenameProduct.kt
@Component
class RenameProduct(private val mutations: MutationTransaction, private val entityManager: EntityManager) {
    fun rename(id: UUID, expectedVersion: Int, title: String): Product = mutations.run {
        entityManager.find(Product::class.java, id)!!.expectVersion(expectedVersion).also { it.title = title }
    }
}
```

`run` opens a new transaction and refuses to run inside another one (`Propagation.NEVER`). `expectVersion` compares with
the version the client saw; `@Version` catches a change that happens between the check and the commit. A failed flush
leaves the Hibernate session unusable and PostgreSQL's transaction aborted, so the **current version for the error is
read after the rollback**, in a new read-only transaction that always uses the primary. A foreign key violation is
handled the same way (see [audit](audit.md): `ConstraintViolationResolver`).

## Pessimistic locks

```kotlin
// file: sp-core-example/src/main/kotlin/ru/spliterash/core/example/data/ReserveStock.kt
@Component
class ReserveStock(private val entityManager: EntityManager) {
    @Transactional(propagation = Propagation.MANDATORY)
    operator fun invoke(id: UUID, amount: Int): Boolean {
        val product = entityManager.find(Product::class.java, id, LockModeType.PESSIMISTIC_WRITE) ?: return false
        if (product.stock < amount) return false
        product.stock -= amount
        return true
    }
}
```

A lock needs a row, so it does not protect a row that is still to be created: for that there is `Upserts`. Limit the wait for
the whole application with `spring.datasource.hikari.connection-init-sql: set lock_timeout = '5s'`: it covers conflicting inserts
too, and Hibernate 7.4 does not apply `jakarta.persistence.lock.timeout` on PostgreSQL. The generic CRUD does *not* lock: do it only where a lost update costs money.

## Upserts bypass the persistence context

```kotlin
// file: sp-core-example/src/main/kotlin/ru/spliterash/core/example/data/ClaimBonus.kt
@Component
class ClaimBonus(private val upserts: Upserts) {
    @Transactional(propagation = Propagation.MANDATORY)
    operator fun invoke(slot: String): Boolean = upserts.insertIfAbsent(BonusClaim().also { it.slot = slot }, "slot")
}
```

An upsert is one SQL statement. Consequences you must know:

* it does not see or update the Hibernate session: the instance you pass stays unmanaged;
* in update mode it bumps the version (`version + 1`, new `updatedAt`, `createdAt` untouched), and a new row gets UUIDv7,
  `version = 0` and times from the `Clock`;
* it is **refused on `@Audited` entities** (`IllegalArgumentException`): the statement would bypass Envers;
* Hibernate post-commit listeners do not see it; the helper announces the change to subscriptions itself (see [events](events.md)).

The Criteria insert with `onConflict` is `@Incubating` in Hibernate 7. `UpsertTest` runs in both modes of
`hibernate.criteria.copy_tree` and fails the build if a Hibernate update breaks it.

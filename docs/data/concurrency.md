# Concurrent access

Optimistic versions are the default; everything else is chosen on purpose.

| Situation | Tool | What the caller sees |
| --- | --- | --- |
| Mutation from a client | `MutationTransaction.run { }` + `expectVersion` | `VersionConflict(type, id, currentVersion)` |
| Internal case that can simply be run again | `ConflictRetry.retryOnConflict { }` | the last exception after 3 attempts |
| Payments, balances, ledgers, critical issuing | `RowLocks.lockForUpdate` | `55P03` after `sp-core.concurrency.lock-timeout` (default 5 s), retryable |
| Hot counter | `Counters.increment` | nothing: one `UPDATE x = x + :d` |
| "Only once" gate, idempotent write | `Upserts.insertIfAbsent` / `Upserts.upsert` | `true` inserted, `false` already there |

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

## Internal cases

```kotlin
// file: sp-core-example/src/main/kotlin/ru/spliterash/core/example/data/DiscountProduct.kt
@Component
class DiscountProduct(private val retry: ConflictRetry, private val entityManager: EntityManager) {
    fun discount(id: UUID, percent: Int) = retry.retryOnConflict(attempts = 3) {
        val product = entityManager.find(Product::class.java, id)!!
        product.price = product.price * (100 - percent) / 100
    }
}
```

Retried failures: `OptimisticLockException` (and its Spring/Hibernate forms), SQLState `40001` (serialization), `40P01`
(deadlock), `55P03` (lock timeout). Every attempt is its own transaction, with a random 20-200 ms pause. Calling it
inside a transaction throws `IllegalTransactionStateException` without running the work: rolling back one attempt would
roll back the caller's work.

## Pessimistic locks

```kotlin
// file: sp-core-example/src/main/kotlin/ru/spliterash/core/example/data/ReserveStock.kt
@Component
class ReserveStock(private val locks: RowLocks) {
    @Transactional(propagation = Propagation.MANDATORY)
    operator fun invoke(id: UUID, amount: Int): Boolean {
        val product = locks.lockForUpdate(Product::class.java, id) ?: return false
        if (product.stock < amount) return false
        product.stock -= amount
        return true
    }
}
```

`lockForUpdate` works only inside a transaction, loads one row by id (`SELECT ... FOR UPDATE`, no joins) and sets
`lock_timeout` for the wait. The default is *not* a lock in the generic CRUD: use it only where a lost update costs money.

## Counters and upserts bypass the persistence context

```kotlin
// file: sp-core-example/src/main/kotlin/ru/spliterash/core/example/data/ClaimBonus.kt
@Component
class ClaimBonus(private val upserts: Upserts) {
    @Transactional(propagation = Propagation.MANDATORY)
    operator fun invoke(slot: String): Boolean = upserts.insertIfAbsent(BonusClaim().also { it.slot = slot }, "slot")
}
```

Both helpers run one SQL statement. Consequences you must know:

* they do not see or update the Hibernate session: `Counters` refreshes a copy loaded in the current transaction,
  `Upserts` leaves the instance you pass unmanaged;
* `Counters` does not bump `@Version` (a hot counter must not conflict); `Upserts` in update mode does (`version + 1`,
  new `updatedAt`, `createdAt` untouched), and a new row gets UUIDv7, `version = 0` and times from the `Clock`;
* both are **refused on `@Audited` entities** (`IllegalArgumentException`): the statement would bypass Envers;
* Hibernate post-commit listeners do not see them; the helpers announce the change to subscriptions themselves (see [events](events.md)).

The Criteria insert with `onConflict` is `@Incubating` in Hibernate 7. `UpsertTest` runs in both modes of
`hibernate.criteria.copy_tree` and fails the build if a Hibernate update breaks it.

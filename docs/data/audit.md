# Audit and history

History is kept only for entities that are marked `@Audited` on purpose. The high-volume game entities
(`AccountItem`, `Match`, `AccountStat`, see `sp-core.audit.forbidden-entities`) must never be audited: marking one stops
the startup with its name.

```kotlin
// file: sp-core-example/src/main/kotlin/ru/spliterash/core/example/data/Promo.kt
@Entity
@Audited
class Promo : BaseEntity() {
    lateinit var title: String
    var discount: Int = 0
}
```

`BaseEntity` already brings `id` and `version` into the history; `createdAt`/`updatedAt` are not audited (the time of a change is
the time of its revision). A relation to a record that is not audited uses
`@Audited(targetAuditMode = RelationTargetAuditMode.NOT_AUDITED)`: the history stores the id of the target.

## What a revision knows

One revision per transaction that changed audited entities, in `history.revinfo`: `occurredAt` (the application `Clock`),
`authorId`, `requestId`, `changeGroupId` and `entityTypes`.

* The author and the request come from the `AuditContextProvider` bean of the application (`authorId()`, and
  `requestId()`, by default the `requestId` entry of the logging context). Without a bean the author is `null`: a system action.
  `authorId` has no foreign key, so audit never blocks deleting an account.
* Every transaction gets its own change group. `ChangeGroup.run(groupId) { ... }` puts the revisions of all transactions that
  the thread runs inside it into one group (bulk operations, templates).
* Each `<entity>_aud` table has a `<field>_mod` flag per field: only the fields that an update touched are `true`. A deletion
  keeps the full last state.

## Reading history

```kotlin
// file: sp-core-example/src/main/kotlin/ru/spliterash/core/example/data/PromoHistory.kt
@Component
class PromoHistory(private val history: HistoryReader) {
    /** The revisions of a promo, newest first. */
    fun of(id: UUID): List<HistoryEntry<Promo>> = history.history(Promo::class.java, id)
```

`HistoryReader.history(type, id, offset, limit)` (Envers' query API, not HQL) returns `HistoryEntry`: revision, time, author,
request, group, kind (`CREATED|UPDATED|DELETED`), version, `changedFields` (empty for a creation: everything is new) and the
snapshot. The `version` column is never listed as a changed field. A record with three changes has four entries.

`HistoryReader.histories(type, ids, offset, limit)` reads the same page for many records in two statements; the `history` field of a list uses it.

## Restoring a version and undoing a group

Both are mutations, `restore<E>` and `rollbackChangeGroup`, with the rights, rules and hooks of an ordinary change: a new revision,
`version + 1`. See [mutations](../api/mutations.md). At most `sp-core.audit.rollback-max-entities` (1000) records are rolled back at once.

## Blocked deletes

PostgreSQL aborts the whole transaction on a foreign key violation, and the Hibernate session is unusable after it, so
`MutationTransaction` lets the transaction roll back first and only then asks the `ConstraintViolationResolver` beans
what to answer. `ForeignKeyViolationResolver` reads the blocking records (at most 20 per attribute, from the model, with
Criteria) in a new read-only transaction on the primary and throws `HasReferencesException(type, id, references)`. If the
references have disappeared meanwhile, the operation is repeated once. The thread can start a new transaction at once.

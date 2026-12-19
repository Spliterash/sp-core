# Reading and the read replica

## Short read transactions

A read case or a DataLoader batch runs in its own read-only transaction: either `@Transactional(readOnly = true)` or
`ReadTransactions.readOnly { }`. The whole GraphQL request is **not** one transaction (DataLoader batches run on other
threads, and a transaction is bound to its thread), and no connection is held between batches.

```kotlin
// file: sp-core-example/src/main/kotlin/ru/spliterash/core/example/data/CategoryProductsLoader.kt
@Component
class CategoryProductsLoader(private val queries: ProductQueries) {
    @Transactional(readOnly = true)
    fun load(categoryIds: Set<UUID>): Map<UUID, List<Product>> = queries.newestPerCategory(categoryIds)
}
```

`DataLoaderTxTest` checks that each batch is a separate read-only transaction and the Hikari pool has no active
connection between two batches.

sp-core sets `spring.jpa.open-in-view=false` (Boot's default is `true`). A lazy association touched after its
transaction ended throws `LazyInitializationException` instead of silently taking a new connection. A change made to an
entity inside a read-only transaction is not written.

`ReadTransactions.forcePrimary { }` runs a new read-only transaction that is always served by the primary: use it when a
read must see the latest data (the version for a conflict error, the references that blocked a delete, an outbox task that
needs fresh data).

## Replica

Routing is off until a replica is configured:

```yaml
spring.datasource.url: jdbc:postgresql://primary:5432/app
sp-core:
  datasource:
    replica:
      url: jdbc:postgresql://replica:5432/app
      username: app_ro
      password: ${REPLICA_PASSWORD}
      sticky-window: 5s
```

With `sp-core.datasource.replica.url` set, the application's `DataSource` becomes a `LazyConnectionDataSourceProxy`: the
real connection is taken at the first statement and, for a read-only transaction, from the replica pool. Everything else
(writes, Flyway, db-scheduler) uses the primary pool. Without the setting the `DataSource` is the plain Hikari pool and
everything goes to the primary.

A routing data source that decides on `isCurrentTransactionReadOnly()` is deliberately not used: with JPA the connection is
taken before the flag is set, which is exactly what the lazy proxy solves.

## Reading your own writes

Replication lags, so after a user's transaction commits their read-only transactions use the primary for
`sp-core.datasource.replica.sticky-window` (default 5 s). The user is the one `AuditContextProvider.authorId()` returns; a
write by an unknown author keeps *all* unknown authors on the primary for the window.

`StickyPrimaryPolicy` is the extension point: `onCommittedWrite()` is called after a commit of a transaction that is not
read-only and `mustUsePrimary()` when a read-only connection is taken. The default `PrincipalWindowStickyPrimaryPolicy`
keeps the last write time per author in memory, so it covers **one instance** of the backend. With several instances use
sticky sessions on the load balancer or provide your own policy bean (for example on Redis). Without a replica the policy
is `NoopStickyPrimaryPolicy` and keeps no state.

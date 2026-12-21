# Queries: Criteria only

HQL, JPQL, `@Query` and `createNativeQuery` are forbidden in application code: `spCoreAssembleSchema` fails the build and
prints `class.method`. Everything below is built with the Hibernate 7 Criteria API and tested on PostgreSQL 17. Several
of these APIs (`jsonValue`, window functions, `onConflict`) are `@Incubating` in Hibernate, so the Hibernate version is
pinned and every primitive has its own test.

All examples are compiled in `sp-core-example`.

## First N children of many parents, and counts

```kotlin
// file: sp-core-example/src/main/kotlin/ru/spliterash/core/example/data/ProductQueries.kt
    @Transactional(readOnly = true)
    fun newestPerCategory(categoryIds: Collection<UUID>): Map<UUID, List<Product>> =
        windows.firstPerParent(Product::class.java, "category", categoryIds, orderBy = "createdAt", limit = 3, descending = true)
```

```kotlin
// file: sp-core-example/src/main/kotlin/ru/spliterash/core/example/data/ProductQueries.kt
    @Transactional(readOnly = true)
    fun countPerCategory(categoryIds: Collection<UUID>): Map<UUID, Long> =
        windows.countPerParent(Product::class.java, "category", categoryIds)
```

`WindowQueries.firstPerParent` numbers the children inside each parent (`row_number() over (partition by parent order by ...)`) in
a derived table and keeps the first `limit`: **one SQL statement** for the whole batch of parents, which is what a DataLoader
batch needs. Every requested parent is a key of the result; a parent without children has an empty list.
`Source.CTE` builds the same query as `WITH ... AS`. `countPerParent` is one `GROUP BY`; a parent without children is `0`.

## A value from a `jsonb` column

```kotlin
// file: sp-core-example/src/main/kotlin/ru/spliterash/core/example/data/ProductQueries.kt
        val weapon = builder.jsonValue(sale.get(Sale::dims), "$.weapon", String::class.java)
        query.multiselect(weapon, builder.sum(sale.get(Sale::amount))).groupBy(weapon)
```

`jsonValue(column, path, type)` casts the scalar at the path to `type` and works in `where`, `group by`, `order by` and
aggregates. A missing key is `NULL`, not an error.

## Fuzzy text search

```kotlin
// file: sp-core-example/src/main/kotlin/ru/spliterash/core/example/data/ProductQueries.kt
        query.select(product).where(builder.search(product.get(Product::title), text))
            .orderBy(builder.desc(builder.searchRank(product.get(Product::title), text)))
```

`search` and `searchRank` are registered with Hibernate by `SpCoreFunctionContributor` (`%>` and `word_similarity` of
`pg_trgm`), so they are typed functions, not strings. The operator is the one a `gin_trgm_ops` index supports:

```sql
CREATE EXTENSION IF NOT EXISTS pg_trgm;   -- db/static/before
CREATE INDEX product_title_trgm_idx ON product USING gin (title gin_trgm_ops);   -- db/static/after
```

The similarity threshold is PostgreSQL's `pg_trgm.word_similarity_threshold` (0.6).

## CTE and derived tables

`JpaCriteriaQuery.with(...)` and `from(subquery)` are used by `WindowQueries`; the test `CteTest` compares their result with
a reference SQL on the same data. Reach for them when a filter must apply to the result of a window function.

## Sequences

`SequenceValues.next("receipt_number_seq")` (package `ru.spliterash.core.internal.sql`) is the only way for application code
to read a sequence: the SQL text lives in the allow-listed internal package.

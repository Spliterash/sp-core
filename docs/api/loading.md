# Loading plan

The number of SQL statements depends only on the shape of the query. `assertSql(n) { }` of sp-core-test counts them through a
Hibernate `StatementInspector`; the numbers below are asserted in `QueryTest`, `SearchTest`, `LimitsTest`.

| Query | Statements |
| --- | --- |
| `products { nodes { title category { name } } }` | 1 (the reference is joined) |
| `products { nodes { title category { id } } }` | 1 (an id-only reference is not loaded) |
| `products { totalCount }` | 1 (`count`) |
| `productCategories(first: 100) { nodes { products(first: 3) { nodes { title } } } }` | 2 (the categories; one window query `row_number() over (partition by category)` for all products) |
| `search(query: ...)` | 1 (`union all` of the searchable entities), +1 per entity type when `entity` is selected |
| a query above the limits | 0 |

The selection is analysed before the query: to-one references down to `sp-core.graphql.fetch-join-depth` (3) that select more than
`id` are fetched with a join that the filter and the order reuse (one join per path). To-many relations are loaded in batches by a
window CTE (`totalCount` of relations by one `group by`). Deeper or remaining references go through a DataLoader per type
(`entity.<Type>`, one `where id in (...)`) inside a `readOnly` transaction, which a read replica can serve.

## Batch loading (N+1)

Nothing has to be registered for the fields of the entities: references, connections, their `totalCount`, metas and `history` get a
batch loader (`BatchLoaderRegistry`, a `DataLoader` per request) at startup.

A handwritten field that reads the database is a `@BatchMapping`: it takes the whole page of parents and runs one query for all of them.

```kotlin
@BatchMapping(typeName = "Match", field = "rankedMatch")
@Transactional(readOnly = true)
fun rankedMatch(matches: List<Match>): Map<Match, RankedMatch?>
```

A `@SchemaMapping` runs once per row, so it is only for values computed from the row itself. A field with arguments cannot be a
`@BatchMapping`: register a loader with `BatchLoaderRegistry` and call `env.getDataLoader(...)` in the `@SchemaMapping`. Check a list
with `measureSql { }`: one row and fifty rows must take the same number of statements.

## Limits

`sp-core.graphql.max-depth` (12) and `max-complexity` (20000) are checked before any data fetcher runs. The cost of a field is 1,
a connection costs its page size times the cost of what is selected in it. A refused query is `QUERY_TOO_COMPLEX` with
`extensions.actual` and `extensions.limit`. The request header `x-disable-introspection` refuses `__schema`/`__type` with `FORBIDDEN`.

## Rights on a joined reference

A conditional `read` of the target is decided for every row in memory: the rows that fail are `FORBIDDEN` for that field only, and the
number of statements does not change. An id-only reference is neither loaded nor checked. Example: `ReferenceAccessTest`.

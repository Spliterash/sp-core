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

The selection is analysed before the query: to-one references down to `spcore.graphql.fetch-join-depth` (3) that select more than
`id` are fetched with a join that the filter and the order reuse (one join per path). To-many relations are loaded in batches by a
window CTE (`totalCount` of relations by one `group by`). Deeper or remaining references go through a DataLoader per type
(`entity.<Type>`, one `where id in (...)`) inside a `readOnly` transaction, which a read replica can serve.

## Limits

`spcore.graphql.max-depth` (12) and `max-complexity` (5000) are checked before any data fetcher runs. The cost of a field is 1,
a connection costs its page size times the cost of what is selected in it. A refused query is `QUERY_TOO_COMPLEX` with
`extensions.actual` and `extensions.limit`. The request header `x-disable-introspection` refuses `__schema`/`__type` with `FORBIDDEN`.

## Not in this version

The per-record decision of a conditional right on a joined reference (`FORBIDDEN` for part of the records at the same number
of statements) needs the policy of the security module; today a reference is checked with the type-level `read`.

# Querying

For every entity: `x(id)` (null when absent), `xs(filter, orderBy, first/after, last/before, limit/offset)` returning a
connection `{ edges { cursor node } nodes pageInfo totalCount }`, and the `@Connection` fields of its parents.

## Filters

```graphql
{ products(filter: { category: { name: { eq: "cases" } }, price: { ge: 100 } }) { nodes { title } } }
```

Per field type: `eq`, `in`, `lt`, `le`, `gt`, `ge`, `between`, `like`, `startsWith`, `search`; `and`/`or`/`not` combine; a reference
field takes the filter of its type. `like` and `startsWith` escape `%`, `_` and `\`. `search` is trigram similarity (`pg_trgm`), a typo
still matches (`SearchTest`). A `FilterOperation` bean adds an operation at runtime.

## Order

`orderBy` is a list of `@oneOf` inputs: `[{ category: { position: ASC } }, { price: DESC }]`; a path may go through references;
enums order by declaration; the id is always the last key, so the order is total.

## Pages

* **Keyset** (`first/after`, `last/before`): the cursor holds the values of the sort keys and a hash of the sorting. NULL keys are
  visited once; a record inserted between pages does not shift them; a cursor of another sorting is `INVALID_CURSOR`.
* **Offset** (`limit/offset`): cannot be mixed with cursors (`BAD_REQUEST`).
* the default size is 20, the largest 1000 (`sp-core.graphql.default-page-size`, `max-page-size`); more is an error, not a cut.
* `totalCount` is counted only when selected: a query for `totalCount` alone is one `count` statement.

Relation windows (a connection of a parent inside a list) accept the same arguments; a cursor with several parents is a
`BAD_REQUEST`. Results of `search` ordered by relevance support `limit/offset` only.

Examples: `QueryTest`, `SearchTest`.

## Custom filter operations

A `FilterOperation` bean annotated `@ApiFilterOperation(name = "divisibleBy", filters = [FilterKind.INT], valueType = "Int")` adds `divisibleBy: Int` to `IntFilter` (and, with `FilterKind.ENUM`, to every enum filter). Override `convert` when the value is not of the type of the property. `like` and `startsWith` are case-insensitive and treat `%`, `_` and `\` as ordinary characters. `search` ranks by similarity when the client sorts by nothing; the build writes `META-INF/sp-core/static/after/200_spcore_searchable.sql` with a trigram index for each `@Searchable` field.

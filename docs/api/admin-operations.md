# Admin operations

## Global search

```graphql
{ search(query: "dragon", types: [Product], first: 20) { type id title score entity { ... on Product { price } } } }
```

Entities with `@Searchable(fields)` are in one `union all` ordered by the best `word_similarity` of their fields. A type the caller
cannot read without a condition is left out. One statement; one more per entity type only when `entity` is selected.

## Bulk update

`bulkUpdateProduct(items: [{ id, expectedVersion }], input: UpdateProductInput!)` (`@Api(bulk = true)`) changes all items in one
transaction. Every item is checked; any failure gives `BulkFailed { items { id error } }` and nothing is changed. More than
`spcore.graphql.bulk.max-items` (500) is `ValidationFailed` at `["items"]`.

## Scheduled operations

```graphql
mutation { scheduleOperation(runAt: "2027-01-01T00:00:00Z", document: "mutation { ... }", variables: "{}") {
  ... on ScheduledOperation { id status } ... on ValidationFailed { violations { path code } } } }
```

* the document is validated against the schema when it is scheduled: one mutation, not `scheduleOperation`/`cancelScheduledOperation`;
  an invalid one is `ValidationFailed` at `["document"]`, nothing is stored;
* the row of `scheduled_operation` (static schema of sp-core) and the queue entry are written in the same transaction (the outbox of
  sp-core-core, so db-scheduler runs it once even with several instances);
* when due the operation runs through the normal GraphQL execution under the rights of the author (`OperationAuthor.runAs`): a
  revoked right gives `FAILED/FORBIDDEN`, a stale `expectedVersion` `FAILED/VERSION_CONFLICT`, success `SUCCEEDED`;
* `cancelScheduledOperation(id, expectedVersion)` turns a `PENDING` operation into `CANCELLED`; the queue entry then does nothing.

`OperationAuthor` is the extension point of the security module (the account of the caller and the switch of the principal);
the default is anonymous.

Examples: `SearchTest`, `MutationsTest` (bulk), `ScheduledOperationTest`, `PolicyTest`.

## Not in this version

A bulk update is one transaction, but a test that the audit revisions share one `changeGroupId` needs an audited entity in the
example and is not written.

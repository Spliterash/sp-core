# Persisted queries

Apollo persisted queries (`extensions.persistedQuery { version: 1, sha256Hash }`): the client sends a hash instead of the text.
Off by default. Configuration:

```yaml
sp-core:
  persisted-queries:
    enabled: true
    strict: false          # true: only the texts of the store run
    storage: DB            # DB or FOLDER
    folder: /etc/app/pq    # FOLDER: *.json manifests, an object { "<sha256>": "<text>" }
    miss-ttl-seconds: 30   # DB: how long an unknown hash is not asked for again
    cache-size: 10000
```

- **Hash only.** The stored text runs; an unknown hash gives `PERSISTED_QUERY_NOT_FOUND` (`extensions.classification`).
- **Hash and text.** The SHA-256 of the text must equal the hash, otherwise `PERSISTED_QUERY_HASH_MISMATCH` and nothing runs.
  In the lenient mode a verified pair is kept in memory (bounded), never written to the store.
- **Strict mode.** Only texts of the store run; any other text, and the registration of a new pair, gives
  `ONLY_PERSISTED_QUERY_ALLOWED` unless the caller has the unconditional global permission `customQuery`.
- **`FOLDER`.** The manifests are read at startup (a missing directory or a hash that is not the SHA-256 of its text stops it) and
  by `reloadPersistedQueries`, which swaps the whole set at once; a failed reload keeps the old set.
- **`DB`.** Table `persisted_query` (static SQL `META-INF/sp-core/static/after/persisted_query.sql`). A text is read by hash on a miss;
  a hash the database did not know is remembered for `miss-ttl-seconds`, so a text uploaded through another replica is visible at once to
  a replica that never asked, and after the TTL to one that did.
- **Mutations.** `uploadPersistedQueries(input: { queries: [PersistedQueryInput!]! })` (permission `uploadPersistedQueries`, `DB` only,
  idempotent `INSERT … ON CONFLICT DO NOTHING`, `ValidationFailed` with `path: ["queries", "2", "hash"]` before anything is written) and
  `reloadPersistedQueries` (permission `reloadPersistedQueries`, `FOLDER` only). They are declared in the fragment
  `graphql/persisted-queries.graphqls` of the module and served by `RuntimeMutation` beans.

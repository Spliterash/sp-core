# Events

Two kinds, for two different jobs.

| | Synchronous entity events | Notifications for subscriptions |
| --- | --- | --- |
| When | inside the transaction, at the call | after a successful commit |
| Receiver | `@EventListener` of the same instance | GraphQL subscribers of all instances |
| Listener fails | the whole operation rolls back | nothing to roll back |
| Carries | the entity, for update also the state **before** | a reference: type, id, version, kind |

## Synchronous events

```kotlin
@Component
class TagListener {
    @EventListener
    fun on(event: EntityCreatedEvent<Tag>) { /* runs in the transaction of the creator */ }

    @EventListener
    fun on(event: EntityUpdatedEvent<Tag>) = println("${event.before.name} -> ${event.entity.name}")
}
```

`EntityEvents` publishes them: `created(entity)`, `deleted(entity)` and `updated(entity) { it.name = "b" }`, which copies
the state before running the change and publishes it as `before`. The events are generic and implement
`ResolvableTypeProvider`, so a listener of `EntityCreatedEvent<Tag>` is not called for other entity types. They are plain
`@EventListener`s, **not** `@TransactionalEventListener`: the exception of a listener rolls the operation back.

## Notifications after the commit

A notification is a reference (`ChangeNotification`: topic, kind `CREATED|UPDATED|DELETED|DOMAIN`, entity type, id,
version, time), never the entity: it is loaded again on every instance, so rights and lazy associations do not leak. Only a
deletion carries the last state, there is nothing left to load.

* **Entity changes** come from Hibernate's post-commit listeners, so every committed change is seen, not only those of CRUD
  cases, and a rollback publishes nothing. Only the entities marked `@Api(subscribe = true)` are published; the rest cause
  no traffic.
* **Domain events**: `postCommit.publish("match.finished", data)` buffers the event until the commit. Outside a transaction
  it is an error.
* **Counters and upserts** bypass Hibernate, so `Counters` and `Upserts` tell the subscribers themselves (the upsert reads
  the id and version of the winning row, and only when somebody subscribes).

Delivery to the subscribers of the same instance is `LocalEventBus`, on a thread of its own: neither the mutation nor another
subscriber waits for a slow one. A subscriber that is `sp-core.events.subscriber-buffer` (1024) events behind is not fed with
gaps: its subscription **ends** with the error `SUBSCRIPTION_LAGGED`, and the client subscribes again and reads the current state.

## Subscriptions to entities

```kotlin
@Entity
@Api(subscribe = true)
class AccountSetting : BaseEntity() { /* ... */ }
```

generates `onAccountSetting(filter: AccountSettingFilter, kinds: [ChangeKind!])` and the permission `AccountSetting.subscribe`.

* **The filter is the one of the list query**, with the same meaning, evaluated in memory. What only the database can answer
  (`search`, the order of strings, `has<Meta>`) is `BAD_REQUEST` when the subscription is opened.
* **A subscription is whole or refused**, as a [list](../api/querying.md) is: the caller needs `subscribe` and `read`, and a condition of either
  must follow from the filter. With `read: account.id == $currentAccountId` the subscription `onAccountSetting` without a filter is `FORBIDDEN`.
* Every connection has one: `onAccountOwnSettings(accountId, filter, kinds)`. For the entity of the caller the id may be left out.
* **A change is loaded once per instance**, not once per subscriber. An id that the filter fixes (`account.id`, `id`)
  is an index: the change goes only to the subscribers of that id, the others are not even evaluated.
* A deletion is judged by the last state, so it reaches those who could see the entity.
* A change that takes an entity *out of* the filter is not reported: the subscriber sees the entities that match.

A handwritten subscription (`@ApiSubscription`) uses the same machine: `EntitySubscriptionEngine.changes(permission, type, filter)`.

## Several instances: Redis

```yaml
sp-core:
  events:
    transport: redis        # default: local
spring.data.redis:
  host: redis
```

The instance delivers locally at once and publishes to the channel `<channel-prefix>:<spring.application.name>:events`
(`sp-core:backend:events`) from a separate thread, so the committing thread never waits for Redis. The receiver skips its
own messages (`origin`), so a subscriber on the publishing instance gets an event once. Redis Pub/Sub is **at most
once**, in order per publishing instance. If Redis is down the commit and the local delivery are not affected; the failure
is logged and counted in `sp_core_events_publish_failures`. A message bigger than `sp-core.events.max-message-bytes`
(64 KB) is a programming error and is counted the same way. The Lettuce command timeout defaults to 2 s here.

### Message format, version 1

```json
{"v":1,"origin":"5c3f0e9e-84b4-4e2a-9d77-0f0a1f6a9c11","eventId":"0198a2d4-6c1e-7b1f-a0c4-4e5b6f1d2a33","topic":"entity.AccountBan","kind":"UPDATED","entityType":"AccountBan","entityId":"0198a2d4-6c1e-7b1f-a0c4-4e5b6f1d2a34","version":4,"occurredAt":"2026-12-19T10:00:00Z","data":null}
```

`kind` is `CREATED`, `UPDATED`, `DELETED` or `DOMAIN`; `data` is the JSON of a domain event, `null` for entity changes. A
receiver skips (with a log line, never an exception) a message with another `v`, malformed JSON, or an unknown `kind`.
Add a field without changing `v`; change the meaning of one by raising `v`.

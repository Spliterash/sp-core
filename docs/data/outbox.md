# Transactional outbox

Work that must happen **after** a commit and must not be lost (issuing an item, a receipt, saving a card, a webhook,
Keycloak, analytics) is queued in the same transaction as the data change and executed by db-scheduler until it
succeeds. A rollback removes the task; a commit makes it visible to the executor.

## Declare a task and queue it

```kotlin
// file: sp-core-example/src/main/kotlin/ru/spliterash/core/example/data/SendReceiptTask.kt
@Component
class SendReceiptTask : OutboxTask<ReceiptData> {
    override val name = "send-receipt"
    override val dataType = ReceiptData::class.java
```

```kotlin
// file: sp-core-example/src/main/kotlin/ru/spliterash/core/example/data/BuyProduct.kt
@Component
class BuyProduct(private val reserve: ReserveStock, private val outbox: Outbox, private val receipt: SendReceiptTask) {
    @Transactional(propagation = Propagation.MANDATORY)
    operator fun invoke(orderId: UUID, productId: UUID, amount: Int): Boolean {
        if (!reserve(productId, amount)) return false
        outbox.afterCommit(receipt, key = orderId.toString()) { ReceiptData(productId, amount) }
        return true
    }
}
```

* every `OutboxTask` bean is registered with the scheduler by name; the task data is stored as JSON (the application's
  Jackson 3 `JsonMapper`) in `scheduled_tasks.task_data`;
* `Outbox.afterCommit` outside a transaction, or in a read-only one, throws `IllegalTransactionStateException`;
* the insert goes through the transaction's JDBC connection, so it commits and rolls back with your data;
* right after the commit the executor is woken up: the task starts at once, not at the next poll
  (`db-scheduler.polling-interval`, 30 s by default);
* a task bean must not inject `Outbox` directly (the scheduler creates the task beans while it starts): use
  `ObjectProvider<Outbox>` or `@Lazy`.

## Keys

The key is unique within the task type. Queueing the same key again while the task has not finished creates nothing and
returns `false`. If two transactions do it at the same moment, the second one waits for the first, **both commit**, and
one task runs. The insert is wrapped in a JDBC savepoint: a duplicate key would otherwise abort the PostgreSQL
transaction of the caller.

Choose the key from the business operation (`orderId`, `match-1:7`), not at random: retrying the whole case then does
not double the work.

## Execution and retries

* `transactional = true` (default): the task runs in its own new transaction on the primary. `transactional = false`:
  no transaction at all, the task manages its own (HTTP calls to payment providers must not hold a connection).
* A failed task is retried with `RetryPolicy.DEFAULT`: 10 s, 20 s, 40 s ... up to 1 hour, and **it is never deleted**:
  issuing and receipts must not be lost. Override `retry` to change the numbers.
* Every failure is logged at `WARN` with the number of failures in a row, counted in the metric
  `sp_core_outbox_failures{task}`, and stored in `scheduled_tasks.consecutive_failures`.
* The scheduler asks the application `Clock`, so tests that move the clock move the scheduler too.

The table comes from `META-INF/sp-core/static/after/scheduled_tasks.sql` and is part of the generated migrations
(see [migrations](migrations.md)).

## In tests

```kotlin
// file: sp-core-example/src/test/kotlin/ru/spliterash/core/example/data/OutboxExampleTest.kt
        assertThat(tx.execute { buy(order, product.id, 2) }).isTrue()

        assertThat(jdbc.queryForObject("select stock from product where id = ?", Int::class.java, product.id)).isEqualTo(3)
        assertThat(receipt.sent).isEmpty()
        drain.runDue()
        assertThat(receipt.sent).containsExactly(ReceiptData(product.id, 2))
```

`ScheduledTasks` (from `sp-core-test`) runs the tasks that are due at the time of the test clock, in the test thread, and
rethrows the exception of a failed task. Set `sp-core.test.outbox-manual=true` so that the background scheduler is paused
and only the drain executes tasks. A task that is not due yet (a delay, a retry pause) is left alone until the test clock
is advanced.

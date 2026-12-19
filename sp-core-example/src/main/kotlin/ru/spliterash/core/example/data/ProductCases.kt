package ru.spliterash.core.example.data

import jakarta.persistence.EntityManager
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import ru.spliterash.core.data.concurrency.ConflictRetry
import ru.spliterash.core.data.concurrency.Counters
import ru.spliterash.core.data.concurrency.MutationTransaction
import ru.spliterash.core.data.concurrency.RowLocks
import ru.spliterash.core.data.concurrency.Upserts
import ru.spliterash.core.data.outbox.Outbox
import ru.spliterash.core.data.outbox.OutboxTask
import ru.spliterash.core.data.concurrency.expectVersion
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/** A client mutation: the client sends the version it saw, a stale one becomes `VersionConflict`. */
@Component
class RenameProduct(private val mutations: MutationTransaction, private val entityManager: EntityManager) {
    fun rename(id: UUID, expectedVersion: Int, title: String): Product = mutations.run {
        entityManager.find(Product::class.java, id)!!.expectVersion(expectedVersion).also { it.title = title }
    }
}

/** An internal operation: every attempt is a new transaction, conflicts are retried. */
@Component
class DiscountProduct(private val retry: ConflictRetry, private val entityManager: EntityManager) {
    fun discount(id: UUID, percent: Int) = retry.retryOnConflict(attempts = 3) {
        val product = entityManager.find(Product::class.java, id)!!
        product.price = product.price * (100 - percent) / 100
    }
}

/** Money-like data: lock the row, then check and change it. A domain case runs inside the caller's transaction. */
@Component
class ReserveStock(private val locks: RowLocks) {
    @Transactional(propagation = Propagation.MANDATORY)
    operator fun invoke(id: UUID, amount: Int): Boolean {
        val product = locks.lockForUpdate(Product::class.java, id) ?: return false
        if (product.stock < amount) return false
        product.stock -= amount
        return true
    }
}

/** A hot counter: one UPDATE, no version bump, no conflicts. */
@Component
class CountView(private val counters: Counters) {
    @Transactional(propagation = Propagation.MANDATORY)
    operator fun invoke(id: UUID) = counters.increment(Product::class.java, id, Product::views, 1)
}

/** An "only once" gate: true for the first caller of a slot, false for everybody else. */
@Component
class ClaimBonus(private val upserts: Upserts) {
    @Transactional(propagation = Propagation.MANDATORY)
    operator fun invoke(slot: String): Boolean = upserts.insertIfAbsent(BonusClaim().also { it.slot = slot }, "slot")
}

data class ReceiptData(val productId: UUID, val amount: Int)

/** The slow, unreliable part of a purchase: it runs after the commit and is repeated until it succeeds. */
@Component
class SendReceiptTask : OutboxTask<ReceiptData> {
    override val name = "send-receipt"
    override val dataType = ReceiptData::class.java

    /** Stands in for the call to a receipt provider. */
    val sent = CopyOnWriteArrayList<ReceiptData>()

    override fun execute(data: ReceiptData) {
        sent += data
    }
}

/** Reserves the stock and queues the receipt in the same transaction: both happen, or neither. */
@Component
class BuyProduct(private val reserve: ReserveStock, private val outbox: Outbox, private val receipt: SendReceiptTask) {
    @Transactional(propagation = Propagation.MANDATORY)
    operator fun invoke(orderId: UUID, productId: UUID, amount: Int): Boolean {
        if (!reserve(productId, amount)) return false
        outbox.afterCommit(receipt, key = orderId.toString()) { ReceiptData(productId, amount) }
        return true
    }
}

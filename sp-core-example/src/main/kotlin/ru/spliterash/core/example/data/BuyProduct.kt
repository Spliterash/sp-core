package ru.spliterash.core.example.data

import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import ru.spliterash.core.data.outbox.Outbox
import java.util.UUID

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

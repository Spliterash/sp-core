package ru.spliterash.core.example.data

import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import ru.spliterash.core.data.concurrency.RowLocks
import java.util.UUID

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

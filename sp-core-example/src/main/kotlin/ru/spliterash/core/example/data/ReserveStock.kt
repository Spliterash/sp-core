package ru.spliterash.core.example.data

import jakarta.persistence.EntityManager
import jakarta.persistence.LockModeType
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/** Money-like data: lock the row, then check and change it. A domain case runs inside the caller's transaction. */
@Component
class ReserveStock(private val entityManager: EntityManager) {
    @Transactional(propagation = Propagation.MANDATORY)
    operator fun invoke(id: UUID, amount: Int): Boolean {
        val product = entityManager.find(Product::class.java, id, LockModeType.PESSIMISTIC_WRITE) ?: return false
        if (product.stock < amount) return false
        product.stock -= amount
        return true
    }
}

package ru.spliterash.core.example.data

import jakarta.persistence.EntityManager
import org.springframework.stereotype.Component
import ru.spliterash.core.data.concurrency.ConflictRetry
import java.util.UUID

/** An internal operation: every attempt is a new transaction, conflicts are retried. */
@Component
class DiscountProduct(private val retry: ConflictRetry, private val entityManager: EntityManager) {
    fun discount(id: UUID, percent: Int) = retry.retryOnConflict(attempts = 3) {
        val product = entityManager.find(Product::class.java, id)!!
        product.price = product.price * (100 - percent) / 100
    }
}

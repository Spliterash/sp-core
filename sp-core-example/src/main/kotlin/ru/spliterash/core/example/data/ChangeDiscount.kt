package ru.spliterash.core.example.data

import jakarta.persistence.EntityManager
import org.springframework.stereotype.Component
import ru.spliterash.core.data.concurrency.MutationTransaction
import ru.spliterash.core.data.concurrency.expectVersion
import java.util.UUID

@Component
class ChangeDiscount(private val mutations: MutationTransaction, private val entityManager: EntityManager) {
    fun change(id: UUID, expectedVersion: Int, discount: Int): Promo = mutations.run {
        entityManager.find(Promo::class.java, id)!!.expectVersion(expectedVersion).also { it.discount = discount }
    }
}

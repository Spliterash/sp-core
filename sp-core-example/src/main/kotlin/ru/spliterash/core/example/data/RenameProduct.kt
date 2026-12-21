package ru.spliterash.core.example.data

import jakarta.persistence.EntityManager
import org.springframework.stereotype.Component
import ru.spliterash.core.data.concurrency.MutationTransaction
import ru.spliterash.core.data.concurrency.expectVersion
import java.util.UUID

/** A client mutation: the client sends the version it saw, a stale one becomes `VersionConflict`. */
@Component
class RenameProduct(private val mutations: MutationTransaction, private val entityManager: EntityManager) {
    fun rename(id: UUID, expectedVersion: Int, title: String): Product = mutations.run {
        entityManager.find(Product::class.java, id)!!.expectVersion(expectedVersion).also { it.title = title }
    }
}

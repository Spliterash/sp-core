package ru.spliterash.core.example.data

import jakarta.persistence.EntityManager
import org.springframework.stereotype.Component
import ru.spliterash.core.data.audit.HistoryEntry
import ru.spliterash.core.data.audit.HistoryReader
import ru.spliterash.core.data.audit.HistoryRestore
import ru.spliterash.core.data.concurrency.MutationTransaction
import ru.spliterash.core.data.concurrency.expectVersion
import java.util.UUID

@Component
class ChangeDiscount(private val mutations: MutationTransaction, private val entityManager: EntityManager) {
    fun change(id: UUID, expectedVersion: Int, discount: Int): Promo = mutations.run {
        entityManager.find(Promo::class.java, id)!!.expectVersion(expectedVersion).also { it.discount = discount }
    }
}

@Component
class PromoHistory(private val history: HistoryReader, private val restore: HistoryRestore) {
    /** The revisions of a promo, newest first. */
    fun of(id: UUID): List<HistoryEntry<Promo>> = history.history(Promo::class.java, id)

    /** Puts the promo back to how it was in [revision]; [expectedVersion] is the version the admin saw. */
    fun restore(id: UUID, revision: Long, expectedVersion: Int): Promo = restore.restoreVersion(Promo::class.java, id, revision, expectedVersion)

    /** Undoes everything one bulk operation did. */
    fun undo(group: UUID) = restore.rollbackGroup(group)
}

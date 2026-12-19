package ru.spliterash.core.data.concurrency

import jakarta.persistence.EntityManager
import jakarta.persistence.LockModeType
import org.springframework.transaction.IllegalTransactionStateException
import org.springframework.transaction.support.TransactionSynchronizationManager
import ru.spliterash.core.data.config.SpCoreProperties
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.internal.sql.LocalSettings
import java.util.UUID

/** Pessimistic locks for the few places where an optimistic conflict is not acceptable: payments, balances, ledgers. */
class RowLocks(private val entityManager: EntityManager, private val properties: SpCoreProperties) {
    /**
     * Loads the record `SELECT ... FOR UPDATE` by id, without joins. Waiting is limited by
     * `sp-core.concurrency.lock-timeout`; the timeout is a PostgreSQL `55P03` error that [ConflictRetry] retries.
     * Returns null when there is no such record.
     */
    fun <E : BaseEntity> lockForUpdate(type: Class<E>, id: UUID): E? {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw IllegalTransactionStateException("lockForUpdate needs an active transaction")
        }
        val builder = entityManager.criteriaBuilder
        val query = builder.createQuery(type)
        val root = query.from(type)
        query.select(root).where(builder.equal(root.get<UUID>(BaseEntity::id.name), id))
        return LocalSettings.withLockTimeout(entityManager, properties.concurrency.lockTimeout) {
            entityManager.createQuery(query).setLockMode(LockModeType.PESSIMISTIC_WRITE).resultList.firstOrNull()
        }
    }
}

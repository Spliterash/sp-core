package ru.spliterash.core.data.read

import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate

/** Marks the current thread as "read from the primary": the routing data source consults it before the sticky policy. */
object PrimaryHint {
    private val depth = ThreadLocal.withInitial { 0 }

    val active: Boolean get() = depth.get() > 0

    fun <T> force(block: () -> T): T {
        depth.set(depth.get() + 1)
        try {
            return block()
        } finally {
            depth.set(depth.get() - 1)
        }
    }
}

/**
 * Short read-only transactions. A read case or a DataLoader batch calls [readOnly] (or is annotated
 * `@Transactional(readOnly = true)`); the connection is taken from the replica when one is configured.
 */
class ReadTransactions(transactionManager: PlatformTransactionManager) {
    private val readOnly = TransactionTemplate(transactionManager).apply { isReadOnly = true }
    private val readOnlyOnPrimary = TransactionTemplate(transactionManager).apply {
        isReadOnly = true
        propagationBehavior = TransactionDefinition.PROPAGATION_REQUIRES_NEW
    }

    /** Runs [block] in a read-only transaction (joins an existing one). Changes made to entities are not written. */
    fun <T> readOnly(block: () -> T): T = run(readOnly, block)

    /**
     * Runs [block] in a new read-only transaction that is always served by the primary: for reads that must see the
     * latest data (the version for a conflict error, the references that blocked a delete).
     */
    fun <T> forcePrimary(block: () -> T): T = PrimaryHint.force { run(readOnlyOnPrimary, block) }

    @Suppress("UNCHECKED_CAST")
    private fun <T> run(template: TransactionTemplate, block: () -> T): T = template.execute { block() } as T
}

package ru.spliterash.core.persistedqueries

import jakarta.persistence.EntityManager
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.data.query.get
import java.time.Clock
import java.time.Duration

/**
 * Reads a text by hash on a miss. Found texts stay in a bounded cache; a hash the database did not know is remembered for
 * [missTtl] only, so a text uploaded through another replica is found at the next request after that.
 */
class DatabasePersistedQueryStore(
    private val entityManager: EntityManager,
    transactionManager: PlatformTransactionManager,
    private val clock: Clock,
    private val missTtl: Duration,
    private val cacheSize: Int,
) : PersistedQueryStore {
    private val transaction = TransactionTemplate(transactionManager).also { it.isReadOnly = true }
    private val found = LruMap(cacheSize)
    private val missing = HashMap<String, java.time.Instant>()

    override fun find(hash: String): String? {
        synchronized(this) {
            found[hash]?.let { return it }
            missing[hash]?.let { until -> if (until.isAfter(clock.instant())) return null else missing.remove(hash) }
        }
        val text = transaction.execute {
            val cb = entityManager.criteriaBuilder
            val query = cb.createQuery(String::class.java)
            val root = query.from(PersistedQuery::class.java)
            entityManager.createQuery(query.select(root.get(PersistedQuery::query)).where(cb.equal(root.get(PersistedQuery::hash), hash))).resultList.firstOrNull()
        }
        synchronized(this) {
            if (text != null) found[hash] = text else {
                if (missing.size >= cacheSize) missing.clear()
                missing[hash] = clock.instant().plus(missTtl)
            }
        }
        return text
    }

    /** Forgets that the hashes were missing, after this replica wrote them. */
    fun written(hashes: Collection<String>) = synchronized(this) { hashes.forEach { missing.remove(it) } }
}

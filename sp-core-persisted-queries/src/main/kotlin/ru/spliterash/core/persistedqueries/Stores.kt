package ru.spliterash.core.persistedqueries

import jakarta.persistence.EntityManager
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration

/** SHA-256 of a text in lower-case hex, the hash of a persisted query. */
fun sha256(text: String): String = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

/** An access-ordered map that drops its least recently used entry beyond [max]; guard it with a lock. */
class LruMap(private val max: Int) : LinkedHashMap<String, String>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > max
}

/** The persisted texts by hash. */
interface PersistedQueryStore {
    /** The text, or null. */
    fun find(hash: String): String?
}

/**
 * The texts of the manifests of a directory. A reload builds a new map and replaces the old one at once, so a request sees
 * either the whole old set or the whole new one; a manifest that cannot be read leaves the old set in place.
 */
class FolderPersistedQueryStore(private val folder: Path, private val json: JsonMapper) : PersistedQueryStore {
    @Volatile
    private var queries: Map<String, String> = load()

    override fun find(hash: String): String? = queries[hash]

    /** Reads the directory again; returns the number of texts. */
    fun reload(): Int {
        val fresh = load()
        queries = fresh
        return fresh.size
    }

    private fun load(): Map<String, String> {
        require(Files.isDirectory(folder)) { "The directory of persisted queries does not exist: $folder" }
        val result = HashMap<String, String>()
        Files.list(folder).use { files ->
            files.filter { it.fileName.toString().endsWith(".json") }.sorted().forEach { file ->
                @Suppress("UNCHECKED_CAST")
                val manifest = json.readValue(Files.readString(file), Map::class.java) as Map<String, String>
                manifest.forEach { (hash, text) ->
                    require(sha256(text) == hash) { "$file: the hash $hash is not the SHA-256 of its text" }
                    result[hash] = text
                }
            }
        }
        return result
    }
}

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
            entityManager.createQuery(query.select(root.get<String>("query")).where(cb.equal(root.get<String>("hash"), hash))).resultList.firstOrNull()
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

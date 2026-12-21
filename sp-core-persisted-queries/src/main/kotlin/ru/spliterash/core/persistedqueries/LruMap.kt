package ru.spliterash.core.persistedqueries

/** An access-ordered map that drops its least recently used entry beyond [max]; guard it with a lock. */
class LruMap(private val max: Int) : LinkedHashMap<String, String>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > max
}

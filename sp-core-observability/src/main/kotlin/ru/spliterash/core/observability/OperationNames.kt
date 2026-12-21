package ru.spliterash.core.observability

import java.util.concurrent.ConcurrentHashMap

/** The names of operations that become a tag: the first [limit] distinct ones; the others and the anonymous operations are `other`. */
class OperationNames(private val limit: Int) {
    private val known = ConcurrentHashMap.newKeySet<String>()

    fun of(name: String?): String = when {
        name.isNullOrBlank() -> OTHER
        name in known || (known.size < limit && known.add(name)) -> name
        else -> OTHER
    }

    companion object {
        const val OTHER = "other"
    }
}

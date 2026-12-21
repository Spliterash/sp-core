package ru.spliterash.core.data.read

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

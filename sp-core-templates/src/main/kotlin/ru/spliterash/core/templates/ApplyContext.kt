package ru.spliterash.core.templates

/** True while a template writes its own entities: those writes are not manual changes. */
object ApplyContext {
    private val depth = ThreadLocal.withInitial { 0 }

    val active: Boolean get() = depth.get() > 0

    fun <T> run(block: () -> T): T {
        depth.set(depth.get() + 1)
        try {
            return block()
        } finally {
            depth.set(depth.get() - 1)
        }
    }
}

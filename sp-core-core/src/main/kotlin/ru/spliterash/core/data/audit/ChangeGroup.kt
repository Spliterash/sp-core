package ru.spliterash.core.data.audit

import ru.spliterash.core.data.entity.Uuid7
import java.util.UUID

/**
 * Puts the revisions of several transactions into one change group, so that a bulk operation can be undone as one.
 * Without it every transaction gets a group of its own.
 */
object ChangeGroup {
    private val current = ThreadLocal<UUID?>()

    fun current(): UUID? = current.get()

    /** Runs [block]; every revision created by this thread inside it belongs to the group [groupId]. */
    fun <T> run(groupId: UUID = Uuid7.next(), block: () -> T): T {
        val previous = current.get()
        current.set(groupId)
        try {
            return block()
        } finally {
            current.set(previous)
        }
    }
}

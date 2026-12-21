package ru.spliterash.core.data.read

/** Without a replica there is nothing to be consistent with, so there is no state. */
object NoopStickyPrimaryPolicy : StickyPrimaryPolicy {
    override fun onCommittedWrite() = Unit

    override fun mustUsePrimary() = false
}

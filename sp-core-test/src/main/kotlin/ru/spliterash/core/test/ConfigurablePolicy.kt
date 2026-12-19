package ru.spliterash.core.test

import ru.spliterash.core.security.policy.AccessPolicy
import ru.spliterash.core.security.policy.AccessPolicy.Access

/** An [AccessPolicy] for tests: everything is allowed until a test takes something away; `reset` gives it all back. */
class ConfigurablePolicy : AccessPolicy {
    private val reads = HashMap<String, Access>()
    private val deniedOperations = HashSet<String>()
    private val deniedActions = HashSet<String>()

    fun reset() {
        reads.clear()
        deniedOperations.clear()
        deniedActions.clear()
    }

    fun read(entity: String, access: Access) {
        reads[entity] = access
    }

    fun deny(entity: String, operation: String) {
        deniedOperations += "$entity.$operation"
    }

    fun denyAction(action: String) {
        deniedActions += action
    }

    override fun read(entity: String): Access = reads[entity] ?: Access.Unconditional
    override fun allows(entity: String, operation: String, record: Any?): Boolean = "$entity.$operation" !in deniedOperations
    override fun allowsAction(action: String, record: Any?): Boolean = action !in deniedActions
    override fun field(entity: String, field: String): Access = Access.Unconditional
}

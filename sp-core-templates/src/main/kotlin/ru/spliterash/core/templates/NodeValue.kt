package ru.spliterash.core.templates

import kotlin.reflect.KClass

/** What a node sets a property to: a value, an entity found by natural key, or a node of the same instance. */
sealed interface NodeValue {
    data class Literal(val value: Any?) : NodeValue

    data class Lookup(val type: KClass<*>, val criteria: Map<String, Any?>) : NodeValue

    data class NodeRef(val key: String) : NodeValue

    /** A value computed from the entity of another node, e.g. a JSON reward that holds its id. */
    data class Derived(val key: String, val transform: (Any) -> Any?) : NodeValue
}

package ru.spliterash.core.templates

import kotlin.reflect.KClass

/** One entity of the desired graph. [bindings] map a property to the path of the parameter or setting that is its value (`params.content`). */
class Node(
    val key: String,
    val type: KClass<*>,
    val values: MutableMap<String, NodeValue> = LinkedHashMap(),
    val bindings: MutableMap<String, String> = LinkedHashMap(),
    val matchBy: MutableList<String> = ArrayList(),
    val metas: MutableMap<KClass<*>, MetaNode> = LinkedHashMap(),
) {
    /** The properties the template manages: the ones it sets or binds. */
    val managed: Set<String> get() = values.keys + bindings.keys

    internal val refs: Set<String> get() = (values.values + metas.values.flatMap { it.values.values }).mapNotNull { (it as? NodeValue.NodeRef)?.key ?: (it as? NodeValue.Derived)?.key }.toSet()
}

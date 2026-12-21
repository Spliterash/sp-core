package ru.spliterash.core.templates

import kotlin.reflect.KClass

/** A meta of a node: set values and bindings of the fields of the meta. */
class MetaNode(val type: KClass<*>, val values: MutableMap<String, NodeValue> = LinkedHashMap(), val bindings: MutableMap<String, String> = LinkedHashMap())

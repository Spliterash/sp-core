package ru.spliterash.core.templates

import kotlin.reflect.KProperty1

class MetaBuilder<M : Any>(private val graph: GraphBuilder, private val meta: MetaNode) {
    fun <R : Any> set(property: KProperty1<M, R?>, ref: Ref<R>) {
        meta.values[property.name] = ref.value
    }

    fun <V> set(property: KProperty1<M, V>, value: V) {
        meta.values[property.name] = NodeValue.Literal(value)
    }

    fun <V> bind(property: KProperty1<M, V>, source: KProperty1<*, V>) {
        val (path, value) = graph.read(source)
        meta.bindings[property.name] = path
        meta.values[property.name] = NodeValue.Literal(value)
    }
}

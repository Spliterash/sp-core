package ru.spliterash.core.templates

import kotlin.reflect.KClass
import kotlin.reflect.KProperty1

class NodeBuilder<T : Any>(private val graph: GraphBuilder, private val node: Node) {
    /** The properties that identify a place: an entity outside any template that has the same values occupies the node. */
    fun matchBy(vararg properties: KProperty1<T, *>) {
        node.matchBy += properties.map { it.name }
    }

    /** A value computed by the template; not reversible to a parameter. */
    fun <V> set(property: KProperty1<T, V>, value: V) {
        node.values[property.name] = NodeValue.Literal(value)
    }

    fun <R : Any> set(property: KProperty1<T, R?>, ref: Ref<R>) {
        node.values[property.name] = ref.value
    }

    /** A value computed from the entity of the node [ref] by [transform] (it runs when that entity exists). */
    fun <R : Any, V> derive(property: KProperty1<T, V>, ref: Ref<R>, transform: (R) -> V) {
        val key = (ref.value as? NodeValue.NodeRef)?.key ?: throw IllegalArgumentException("derive needs the ref of a node")
        @Suppress("UNCHECKED_CAST")
        node.values[property.name] = NodeValue.Derived(key) { transform(it as R) }
    }

    /** The value of the property is the parameter or setting [source]: the override can be pushed back into it. */
    fun <V> bind(property: KProperty1<T, V>, source: KProperty1<*, V>) {
        val (path, value) = graph.read(source)
        node.bindings[property.name] = path
        node.values[property.name] = NodeValue.Literal(value)
    }

    fun <M : Any> meta(type: KClass<M>, block: MetaBuilder<M>.() -> Unit) {
        MetaBuilder<M>(graph, node.metas.getOrPut(type) { MetaNode(type) }).block()
    }

    inline fun <reified M : Any> meta(noinline block: MetaBuilder<M>.() -> Unit) = meta(M::class, block)
}

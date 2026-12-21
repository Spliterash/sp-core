package ru.spliterash.core.templates

import kotlin.reflect.KClass
import kotlin.reflect.KProperty1
import kotlin.reflect.full.instanceParameter

/** The DSL a template describes its graph with. [params] and [settings] are what `bind` reads. */
class GraphBuilder(val params: Any, val settings: Any) {
    internal val nodes = LinkedHashMap<String, Node>()
    internal val duplicates = ArrayList<String>()

    fun <T : Any> node(type: KClass<T>, key: String, block: NodeBuilder<T>.() -> Unit) {
        val node = Node(key, type)
        if (nodes.putIfAbsent(key, node) != null) duplicates += key
        NodeBuilder<T>(this, node).block()
    }

    inline fun <reified T : Any> node(key: String, noinline block: NodeBuilder<T>.() -> Unit) = node(T::class, key, block)

    /** An entity of type [T] found by the values of its properties. */
    inline fun <reified T : Any> lookup(vararg criteria: Pair<KProperty1<T, *>, Any?>): Ref<T> =
        Ref(NodeValue.Lookup(T::class, criteria.associate { it.first.name to it.second }))

    /** Another node of this graph. */
    fun <T : Any> ref(key: String): Ref<T> = Ref(NodeValue.NodeRef(key))

    /** The path and the value of the parameter or the setting [source] reads. */
    internal fun <V> read(source: KProperty1<*, V>): Pair<String, V> {
        val owner = source.instanceParameter?.type?.classifier
        val (root, instance) = when (owner) {
            params::class -> "params" to params
            settings::class -> "settings" to settings
            else -> throw IllegalArgumentException("bind needs a property of the parameters (${params::class.simpleName}) or of the settings (${settings::class.simpleName}), not of $owner")
        }
        @Suppress("UNCHECKED_CAST")
        return "$root.${source.name}" to (source as KProperty1<Any, V>).get(instance)
    }

    internal fun build(template: String, allowed: Set<KClass<*>>): Graph {
        if (duplicates.isNotEmpty()) throw TemplateGraphException(template, "duplicate key ${duplicates.first()}")
        nodes.values.firstOrNull { it.type !in allowed }?.let { throw TemplateGraphException(template, "node ${it.key} has type ${it.type.simpleName}, which the template does not generate") }
        for (node in nodes.values) node.refs.firstOrNull { it !in nodes }?.let { throw TemplateGraphException(template, "node ${node.key} refers to $it, which does not exist") }
        // Kahn: a node is ready when everything it refers to is placed; the order of declaration breaks ties.
        val placed = LinkedHashMap<String, Node>()
        val pending = LinkedHashMap(nodes)
        while (pending.isNotEmpty()) {
            val ready = pending.values.firstOrNull { n -> n.refs.all { it in placed } }
                ?: throw TemplateGraphException(template, "the references of nodes form a cycle: ${pending.keys.joinToString()}")
            placed[ready.key] = ready
            pending.remove(ready.key)
        }
        return Graph(placed.values.toList())
    }
}

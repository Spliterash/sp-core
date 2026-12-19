package ru.spliterash.core.templates

import kotlin.reflect.KClass
import kotlin.reflect.KProperty1
import kotlin.reflect.full.instanceParameter

/** A build error of the desired graph: a bug of the template, not of the caller. */
class TemplateGraphException(val template: String, message: String) : RuntimeException("Template $template: $message", null, true, false)

/** What a node sets a property to: a value, an entity found by natural key, or a node of the same instance. */
sealed interface NodeValue {
    data class Literal(val value: Any?) : NodeValue

    data class Lookup(val type: KClass<*>, val criteria: Map<String, Any?>) : NodeValue

    data class NodeRef(val key: String) : NodeValue

    /** A value computed from the entity of another node, e.g. a JSON reward that holds its id. */
    data class Derived(val key: String, val transform: (Any) -> Any?) : NodeValue
}

/** A reference to an entity of type [T], to be resolved when the plan is made. */
class Ref<T : Any> @PublishedApi internal constructor(@PublishedApi internal val value: NodeValue)

/** A meta of a node: set values and bindings of the fields of the meta. */
class MetaNode(val type: KClass<*>, val values: MutableMap<String, NodeValue> = LinkedHashMap(), val bindings: MutableMap<String, String> = LinkedHashMap())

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

/** The desired graph in creation order: a node comes after the nodes it refers to. */
class Graph(val nodes: List<Node>) {
    private val byKey = nodes.associateBy { it.key }

    operator fun get(key: String): Node? = byKey[key]
}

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

/** A template: the typed parameters of an instance and the settings of the template give the desired graph. */
interface TemplateDefinition<P : Any, S : Any> {
    /** The settings a new installation starts with. */
    fun defaultSettings(): S

    /** Describes the graph; pure: the same parameters and settings give the same keys. */
    fun GraphBuilder.desiredGraph(params: P, settings: S)

    /** Rules of the parameters; the paths are relative to them. */
    fun violations(params: P): List<ru.spliterash.core.annotations.Violation> = emptyList()

    /** Rules of the parameters that also read the settings of the template; what the runtime calls. */
    fun violations(params: P, settings: S): List<ru.spliterash.core.annotations.Violation> = violations(params)

    /** Rules of the settings; the paths are relative to them. */
    fun settingsViolations(settings: S): List<ru.spliterash.core.annotations.Violation> = emptyList()
}

package ru.spliterash.core.gradle.analysis

import org.objectweb.asm.tree.AnnotationNode
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.MethodNode

/** A field of the schema that a handwritten Spring for GraphQL mapping method declares through its Kotlin signature. */
internal class MappingField(val parent: String, val name: String, val arguments: List<Pair<String, String>>, val type: String, val method: String) {
    val sdl: String get() = name + (if (arguments.isEmpty()) "" else arguments.joinToString(", ", "(", ")") { "${it.first}: ${it.second}" }) + ": " + type
}

/**
 * Finds `@SchemaMapping`, `@BatchMapping`, `@QueryMapping`, `@MutationMapping` and `@SubscriptionMapping` methods and describes them as schema fields:
 * the result type and the `@Argument` parameters with the nullability that only the Kotlin metadata knows.
 */
internal object MappingReader {
    private const val PKG = "Lorg/springframework/graphql/data/method/annotation/"
    private const val SCHEMA = PKG + "SchemaMapping;"
    private const val BATCH = PKG + "BatchMapping;"
    private const val QUERY = PKG + "QueryMapping;"
    private const val MUTATION = PKG + "MutationMapping;"
    private const val SUBSCRIPTION = PKG + "SubscriptionMapping;"
    private const val ARGUMENT = PKG + "Argument;"

    private val SCALARS = mapOf(
        "kotlin.String" to "String", "kotlin.Int" to "Int", "kotlin.Long" to "Long", "kotlin.Double" to "Float", "kotlin.Float" to "Float",
        "kotlin.Boolean" to "Boolean", "java.util.UUID" to "ID", "java.time.Instant" to "Instant", "java.time.Duration" to "Duration",
    )
    private val LISTS = setOf("kotlin.collections.List", "kotlin.collections.Collection", "kotlin.collections.Set", "kotlin.collections.Iterable", "java.util.List", "java.util.Collection")
    private val WRAPPERS = setOf("reactor.core.publisher.Mono", "java.util.concurrent.CompletableFuture", "java.util.Optional")

    /** A stream of events: each event is a value of the element type, so its nullability stays. */
    private val STREAMS = setOf("reactor.core.publisher.Flux", "org.reactivestreams.Publisher")

    fun read(index: ClassIndex, model: ApiModel): List<MappingField> {
        val names = HashMap<String, String>().apply {
            model.entities.forEach { put(it.className, it.name) }
            model.json.forEach { put(it.className, it.name) }
            model.enums.forEach { put(it.className, it.name) }
        }
        val result = ArrayList<MappingField>()
        for (c in index.byName.values.sortedBy { it.name }) for (m in c.methods.sortedBy { it.name + it.desc }) field(c, m, names)?.let { result += it }
        return result
    }

    private fun field(c: ClassNode, m: MethodNode, names: Map<String, String>): MappingField? {
        val annotations = m.visibleAnnotations.orEmpty()
        val mapping = annotations.firstOrNull { it.desc in setOf(SCHEMA, BATCH, QUERY, MUTATION, SUBSCRIPTION) } ?: return null
        val where = c.name.replace('/', '.') + "." + m.name
        val function = KotlinSignatures.function(c, m.name, m.desc)
            ?: throw SpCoreAnalysisException("$where: @${mapping.desc.substringAfterLast('/').removeSuffix(";")} on a method without Kotlin metadata; declare its field in a .graphqls fragment")
        val name = mapping.string("name") ?: mapping.string("field") ?: mapping.string("value") ?: m.name
        val classMapping = c.visibleAnnotations.orEmpty().firstOrNull { it.desc == SCHEMA }
        val parent = when (mapping.desc) {
            QUERY -> "Query"
            MUTATION -> "Mutation"
            SUBSCRIPTION -> "Subscription"
            else -> mapping.string("typeName") ?: classMapping?.string("typeName") ?: sourceType(mapping.desc, function, names)
                ?: throw SpCoreAnalysisException("$where: the parent type of $name is unknown; set typeName")
        }
        val arguments = function.parameters.mapIndexedNotNull { i, (paramName, type) ->
            val argument = m.visibleParameterAnnotations?.getOrNull(i).orEmpty().firstOrNull { it.desc == ARGUMENT } ?: return@mapIndexedNotNull null
            (argument.string("name") ?: argument.string("value") ?: paramName) to graphql(type, names, where, paramName)
        }
        val result = if (mapping.desc == BATCH) batchValue(function.returnType) else function.returnType
        return MappingField(parent, name, arguments, graphql(result, names, where, "the result"), where)
    }

    /** `Map<Account, V>` of a batch mapping, `account: Account` of a schema mapping: the parent is the type of the source. */
    private fun sourceType(kind: String, f: KFunction, names: Map<String, String>): String? {
        val source = if (kind == BATCH) (f.returnType.takeIf { it.className == "kotlin.collections.Map" }?.arguments?.firstOrNull() ?: f.parameters.firstOrNull()?.second?.arguments?.firstOrNull())
        else f.parameters.firstOrNull()?.second
        return source?.let { names[it.className] ?: it.className.substringAfterLast('.') }
    }

    private fun batchValue(t: KType): KType = when (t.className) {
        "kotlin.collections.Map" -> t.arguments.getOrNull(1) ?: t
        in LISTS -> t.arguments.firstOrNull() ?: t
        else -> t
    }

    private fun graphql(t: KType, names: Map<String, String>, where: String, what: String): String {
        if (t.className in STREAMS) return graphql(t.arguments.firstOrNull() ?: t, names, where, what)
        if (t.className in WRAPPERS) return graphql(t.arguments.firstOrNull() ?: t, names, where, what).removeSuffix("!")
        val base = when {
            t.className in LISTS -> "[" + graphql(t.arguments.single(), names, where, what) + "]"
            t.className in SCALARS -> SCALARS.getValue(t.className)
            t.className == "kotlin.Unit" || t.className == "kotlin.Any" || t.className.startsWith("kotlin.collections.") ->
                throw SpCoreAnalysisException("$where: $what has the type ${t.className}, which cannot be expressed in GraphQL")
            else -> names[t.className] ?: t.className.substringAfterLast('.')
        }
        return if (t.nullable) base else "$base!"
    }

    private fun AnnotationNode.string(name: String): String? {
        val values = values ?: return null
        for (i in 0 until values.size step 2) if (values[i] == name) return (values[i + 1] as? String)?.takeIf { it.isNotEmpty() }
        return null
    }
}

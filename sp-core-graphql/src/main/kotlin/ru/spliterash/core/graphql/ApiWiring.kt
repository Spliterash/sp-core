package ru.spliterash.core.graphql

import graphql.GraphQLError
import graphql.execution.DataFetcherExceptionHandlerParameters
import graphql.language.InterfaceTypeDefinition
import graphql.language.ObjectTypeDefinition
import graphql.language.UnionTypeDefinition
import graphql.parser.Parser
import graphql.schema.DataFetcher
import graphql.schema.DataFetchingEnvironment
import graphql.schema.DataFetchingFieldSelectionSet
import graphql.schema.SelectedField
import graphql.schema.TypeResolver
import graphql.GraphqlErrorBuilder
import org.slf4j.LoggerFactory
import org.springframework.core.io.ClassPathResource
import org.springframework.graphql.execution.BatchLoaderRegistry
import org.springframework.graphql.execution.DataFetcherExceptionResolverAdapter
import org.springframework.graphql.execution.ErrorType
import org.springframework.graphql.execution.RuntimeWiringConfigurer
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.AuthenticationException
import reactor.core.publisher.Mono
import ru.spliterash.core.annotations.ApiException
import ru.spliterash.core.annotations.ValidationFailedException
import ru.spliterash.core.annotations.Violation
import ru.spliterash.core.data.concurrency.MutationTransaction
import ru.spliterash.core.graphql.api.ApiDescriptor
import ru.spliterash.core.graphql.api.ApiField
import ru.spliterash.core.graphql.api.ApiKind
import ru.spliterash.core.graphql.api.BulkItemRef
import ru.spliterash.core.graphql.api.BulkResult
import ru.spliterash.core.graphql.api.DeletedResult
import ru.spliterash.core.graphql.api.ProxyIds
import ru.spliterash.core.graphql.api.ScalarValue
import ru.spliterash.core.graphql.query.LoadPlan
import ru.spliterash.core.graphql.query.PageArgs
import ru.spliterash.core.graphql.query.PageData
import ru.spliterash.core.graphql.query.QueryEngine
import ru.spliterash.core.security.policy.AccessPolicy
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CompletableFuture

/** The unions, interfaces and objects of the assembled schema: the runtime registers type resolvers for the first two. */
class SchemaIndex(text: String) {
    val unions: Set<String>
    val interfaces: Set<String>

    init {
        val definitions = Parser().parseDocument(text).definitions
        unions = definitions.filterIsInstance<UnionTypeDefinition>().map { it.name }.toSet()
        interfaces = definitions.filterIsInstance<InterfaceTypeDefinition>().map { it.name }.toSet()
    }

    companion object {
        fun load(classLoader: ClassLoader = Thread.currentThread().contextClassLoader ?: SchemaIndex::class.java.classLoader): SchemaIndex =
            ClassPathResource(Manifest.SCHEMA_LOCATION, classLoader).inputStream.use { SchemaIndex(String(it.readBytes())) }
    }
}

/** The key of one relation of one parent: the arguments are part of it, parents with the same arguments are loaded together. */
data class RelationKey(val parent: UUID, val args: Map<String, Any?>)

/** Implements the relay types only so that Spring GraphQL passes the value through its own connection adaptation untouched. */
class ConnectionEdge(val cursorText: String?, private val item: Any) : graphql.relay.Edge<Any> {
    override fun getNode(): Any = item
    override fun getCursor(): graphql.relay.ConnectionCursor = graphql.relay.DefaultConnectionCursor(cursorText ?: "")
}

class PageInfoValue(private val next: Boolean, private val previous: Boolean, val startText: String?, val endText: String?) : graphql.relay.PageInfo {
    override fun getStartCursor(): graphql.relay.ConnectionCursor? = startText?.let { graphql.relay.DefaultConnectionCursor(it) }
    override fun getEndCursor(): graphql.relay.ConnectionCursor? = endText?.let { graphql.relay.DefaultConnectionCursor(it) }
    override fun isHasPreviousPage(): Boolean = previous
    override fun isHasNextPage(): Boolean = next
}

/** A connection of the response; the page and the total are read when a field of them is requested. */
class ConnectionValue(private val page: () -> PageData<Any>, private val total: () -> Long, val countLoader: Pair<String, RelationKey>? = null) : graphql.relay.Connection<Any> {
    private val data by lazy { page() }

    override fun getEdges(): List<graphql.relay.Edge<Any>> = data.items.mapIndexed { i, node -> ConnectionEdge(data.cursors[i], node) }
    val nodes get() = data.items
    override fun getPageInfo(): graphql.relay.PageInfo = PageInfoValue(data.hasNext, data.hasPrevious, data.cursors.firstOrNull(), data.cursors.lastOrNull())
    fun totalCount(): Long = total()

}

private fun graphql.schema.idl.RuntimeWiring.Builder.typeOf(name: String, block: (graphql.schema.idl.TypeRuntimeWiring.Builder) -> Unit) {
    type(name) { block(it); it }
}

/** Registers everything the runtime knows about the schema: fetchers of the roots and entities, type resolvers, data loaders. */
class ApiWiring(
    private val registry: ApiRegistry,
    private val schema: SchemaIndex,
    private val engine: QueryEngine,
    private val transaction: MutationTransaction,
    private val errors: ApiErrorMapper,
    private val policy: AccessPolicy,
    private val properties: ApiProperties,
    private val loaders: BatchLoaderRegistry,
    private val search: GlobalSearch,
    private val groups: ReferenceGroups,
    private val reads: ru.spliterash.core.data.read.ReadTransactions,
    private val scheduled: () -> ru.spliterash.core.graphql.scheduled.ScheduledOperations?,
) : RuntimeWiringConfigurer {
    private val log = LoggerFactory.getLogger(ApiWiring::class.java)
    private val manifest get() = registry.manifest

    override fun configure(builder: graphql.schema.idl.RuntimeWiring.Builder) {
        val resolver = TypeResolver { env ->
            val value: Any = env.getObject<Any>()!!
            val name = when (value) {
                is ApiErrorValue -> value.typeName
                is DeletedResult -> "Deleted"
                is BulkResult -> value.type
                is ScalarValue -> value.type + "Value"
                is ru.spliterash.core.graphql.scheduled.ScheduledOperation -> "ScheduledOperation"
                else -> registry.typeNameOf(value)
            }
            name?.let { env.schema.getObjectType(it) }
        }
        (schema.unions + schema.interfaces).forEach { name -> builder.typeOf(name) { it.typeResolver(resolver) } }

        for (d in registry.entities.values) entityFetchers(builder, d)
        for (j in registry.jsonByClass.values) builder.typeOf(j.name) { t -> j.fields.forEach { f -> @Suppress("UNCHECKED_CAST") t.dataFetcher(f.name, DataFetcher { env -> (f as ApiField<Any>).read(env.getSource<Any>()!!) }) } }

        builder.typeOf("Query") { t ->
            if (manifest.entities.any { it.searchable.isNotEmpty() }) {
                t.dataFetcher("search", DataFetcher { env -> search.search(env.getArgument<String>("query")!!, env.getArgument<List<String>>("types"), env.getArgument<Int>("first") ?: properties.defaultPageSize) })
            }
            t.dataFetcher("whereUsed", DataFetcher { env -> whereUsed(env.getArgument<String>("type")!!, UUID.fromString(env.getArgument<String>("id"))) })
            for (d in registry.entities.values) {
                t.dataFetcher(d.name.replaceFirstChar { it.lowercase() }, DataFetcher { env -> engine.byId(d as ApiDescriptor<Any>, UUID.fromString(env.getArgument<String>("id"))) })
                t.dataFetcher(plural(d), connectionFetcher(d, null))
            }
            for (c in manifest.connections.filter { !it.custom }) {
                val child = registry.entity(c.child)
                val parent = c.parent.replaceFirstChar { it.lowercase() }
                t.dataFetcher(parent + c.name.replaceFirstChar { it.uppercase() }, connectionFetcher(child, c.field!!) { env -> UUID.fromString(env.getArgument<String>(parent + "Id")) })
            }
        }
        for (d in registry.entities.values) {
            builder.typeOf(d.name + "Connection") { it.dataFetcher("totalCount", totalCount()) }
            builder.typeOf(d.name + "Edge") { it.dataFetcher("cursor", DataFetcher { env -> env.getSource<ConnectionEdge>()!!.cursorText }) }
        }
        builder.typeOf("SearchHit") {
            it.dataFetcher("entity", DataFetcher { env ->
                val hit = env.getSource<SearchHit>()!!
                env.getDataLoader<UUID, Any>("entity.${hit.type}")!!.load(hit.id)
            })
        }
        builder.typeOf("PageInfo") {
            it.dataFetcher("startCursor", DataFetcher { env -> env.getSource<PageInfoValue>()!!.startText })
            it.dataFetcher("endCursor", DataFetcher { env -> env.getSource<PageInfoValue>()!!.endText })
        }

        builder.typeOf("Mutation") { t ->
            for (op in manifest.operations.filter { it.kind == "MUTATION" && it.field != null }) {
                val handler = handler(op.field!!) ?: continue
                t.dataFetcher(op.field, mutation(op.field, null, handler))
            }
            if (scheduled() != null) {
                t.dataFetcher("scheduleOperation", mutation("scheduleOperation", listOf("ValidationFailed")) { env ->
                    scheduled()!!.schedule(env.getArgument<java.time.Instant>("runAt")!!, env.getArgument<String>("document")!!, env.getArgument<String>("variables"))
                })
                t.dataFetcher("cancelScheduledOperation", mutation("cancelScheduledOperation", listOf("NotFound", "VersionConflict", "ValidationFailed")) { env ->
                    scheduled()!!.cancel(UUID.fromString(env.getArgument<String>("id")), env.getArgument<Int>("expectedVersion")!!)
                })
            }
        }
    }

    /** Who refers to the record: foreign keys and ids in JSON. The caller must be able to read the target; ids are given only for types readable without a condition. */
    @Suppress("UNCHECKED_CAST")
    private fun whereUsed(type: String, id: UUID): List<ru.spliterash.core.annotations.ReferenceGroup> {
        val descriptor = registry.entity(type) as ApiDescriptor<Any>
        return when (val access = policy.read(type)) {
            AccessPolicy.Access.None -> throw AccessDeniedException("$type is not readable")
            AccessPolicy.Access.Unconditional -> reads.readOnly { groups.find(type, id) }
            is AccessPolicy.Access.Conditional -> reads.readOnly {
                val record = engine.byId(descriptor, id) ?: return@readOnly emptyList()
                if (!access.check(org.hibernate.Hibernate.unproxy(record))) throw AccessDeniedException("$type $id is not readable")
                groups.find(type, id)
            }
        }
    }

    private fun plural(d: ApiDescriptor<*>) = manifest.entity(d.name)?.plural ?: d.plural

    // ---- entities

    @Suppress("UNCHECKED_CAST")
    private fun entityFetchers(builder: graphql.schema.idl.RuntimeWiring.Builder, d: ApiDescriptor<*>) {
        val entity = d as ApiDescriptor<Any>
        loaders.forName<UUID, Any>("entity.${d.name}").registerMappedBatchLoader { ids, _ -> Mono.fromCallable { engine.byIds(entity, ids) } }
        builder.typeOf(d.name) { t ->
            for (f in entity.fields) {
                t.dataFetcher(
                    f.name,
                    when {
                        f.name == "id" -> DataFetcher { env -> ProxyIds.idOf(env.getSource()) }
                        f.kind == ApiKind.ENTITY -> referenceFetcher(f)
                        else -> DataFetcher { env -> f.read(env.getSource()!!) }
                    },
                )
            }
            for (c in manifest.connections.filter { it.parent == d.name && !it.custom }) t.dataFetcher(c.name, relationFetcher(d.name, c))
        }
    }

    /** A reference is read from the join the query made, or, when it is a proxy that nobody loaded, through a batch loader. */
    private fun referenceFetcher(f: ApiField<Any>) = DataFetcher<Any?> { env ->
        val value = f.read(env.getSource()!!) ?: return@DataFetcher null
        val onlyId = env.selectionSet.immediateFields.all { it.name == "id" || it.name == "__typename" }
        if (onlyId) return@DataFetcher value
        // The target's own read right decides, not the owner's: nothing is read for a type the caller cannot read, and a conditional
        // right is checked on the record that was loaded anyway (the join of the query or the batch of the loader), so no SQL is added.
        val access = policy.read(f.typeName)
        if (access == AccessPolicy.Access.None) throw AccessDeniedException("${f.typeName} is not readable")
        fun checked(record: Any?): Any? =
            if (record != null && access is AccessPolicy.Access.Conditional && !access.check(org.hibernate.Hibernate.unproxy(record))) throw AccessDeniedException("${f.typeName} is not readable")
            else record
        val proxy = value as? org.hibernate.proxy.HibernateProxy
        if (proxy == null || !proxy.hibernateLazyInitializer.isUninitialized) checked(value)
        else env.getDataLoader<UUID, Any>("entity.${f.typeName}")!!.load(proxy.hibernateLazyInitializer.identifier as UUID).thenApply { checked(it) }
    }

    // ---- connections

    private fun loadPlan(selection: DataFetchingFieldSelectionSet, d: ApiDescriptor<*>): LoadPlan =
        refPlan(selection.getFields("nodes") + selection.getFields("edges/node"), d, 1)

    private fun refPlan(fields: List<SelectedField>, d: ApiDescriptor<*>, depth: Int): LoadPlan {
        if (depth > properties.fetchJoinDepth) return LoadPlan.NONE
        val children = fields.flatMap { it.selectionSet.immediateFields }
        val refs = LinkedHashMap<String, LoadPlan>()
        for (f in d.fields.filter { it.kind == ApiKind.ENTITY }) {
            val selected = children.filter { it.name == f.name }
            if (selected.isEmpty() || selected.all { s -> s.selectionSet.immediateFields.all { it.name == "id" || it.name == "__typename" } }) continue
            if (policy.read(f.typeName) == AccessPolicy.Access.None) continue
            refs[f.name] = refPlan(selected, registry.entity(f.typeName), depth + 1)
        }
        return if (refs.isEmpty()) LoadPlan.NONE else LoadPlan(refs)
    }

    @Suppress("UNCHECKED_CAST")
    private fun connectionFetcher(d: ApiDescriptor<*>, parentAttribute: String?, parent: ((DataFetchingEnvironment) -> UUID)? = null) = DataFetcher<Any?> { env ->
        val entity = d as ApiDescriptor<Any>
        val args = PageArgs.of(env.arguments)
        val plan = loadPlan(env.selectionSet, d)
        val base: ((jakarta.persistence.criteria.From<*, *>, org.hibernate.query.criteria.HibernateCriteriaBuilder) -> jakarta.persistence.criteria.Predicate)? = parent?.let { p ->
            val id = p(env)
            return@let { root, cb -> cb.equal(root.get<Any>(parentAttribute!!).get<UUID>("id"), id) }
        }
        ConnectionValue({ engine.page(entity, args, plan, base) }, { engine.count(entity, args, base) })
    }

    @Suppress("UNCHECKED_CAST")
    private fun relationFetcher(parentName: String, c: ManifestConnection): DataFetcher<Any?> {
        val child = registry.entity(c.child) as ApiDescriptor<Any>
        val field = c.field!!
        val loader = "rel.$parentName.${c.name}"
        loaders.forName<RelationKey, PageData<Any>>(loader).registerMappedBatchLoader { keys, _ ->
            Mono.fromCallable {
                val result = HashMap<RelationKey, PageData<Any>>()
                for ((raw, group) in keys.groupBy { it.args }) {
                    val args = PageArgs.of(raw)
                    if (group.size == 1) {
                        val id = group.single().parent
                        result[group.single()] = engine.page(child, args, LoadPlan.NONE) { root, cb -> cb.equal(root.get<Any>(field).get<UUID>("id"), id) }
                    } else {
                        if (args.hasCursor) throw BadRequestException("after, before and offset need a single parent; ${c.name} was requested for ${group.size} parents")
                        val windows = engine.windows(child, field, group.map { it.parent }, args, LoadPlan.NONE)
                        group.forEach { result[it] = windows.getValue(it.parent) }
                    }
                }
                result
            }
        }
        loaders.forName<RelationKey, Long>("$loader#count").registerMappedBatchLoader { keys, _ ->
            Mono.fromCallable {
                val result = HashMap<RelationKey, Long>()
                for ((raw, group) in keys.groupBy { it.args }) {
                    val counts = engine.countsPerParent(child, field, group.map { it.parent }, PageArgs.of(raw))
                    group.forEach { result[it] = counts.getValue(it.parent) }
                }
                result
            }
        }
        return DataFetcher { env ->
            val id = ProxyIds.idOf(env.getSource())!!
            val key = RelationKey(id, env.arguments)
            env.getDataLoader<RelationKey, PageData<Any>>(loader)!!.load(key).thenApply { page -> ConnectionValue({ page }, { 0 }, "$loader#count" to key) }
        }
    }

    private fun totalCount() = DataFetcher<Any?> { env ->
        val value = env.getSource<ConnectionValue>()!!
        value.countLoader?.let { (loader, key) -> env.getDataLoader<RelationKey, Long>(loader)!!.load(key).thenApply { it.toInt() } } ?: value.totalCount().toInt()
    }

    // ---- mutations

    @Suppress("UNCHECKED_CAST")
    private fun handler(field: String): ((DataFetchingEnvironment) -> Any)? {
        registry.actions[field]?.let { a ->
            return { env ->
                val rest = env.arguments.filterKeys { it != "id" && it != "expectedVersion" }
                a.invoke(env.getArgument<String>("id")?.let(UUID::fromString), env.getArgument("expectedVersion"), rest)
            }
        }
        for ((name, crud) in registry.crud) {
            val input = { env: DataFetchingEnvironment -> (env.getArgument<Map<String, Any?>>("input")).orEmpty() }
            val id = { env: DataFetchingEnvironment -> UUID.fromString(env.getArgument<String>("id")) }
            when (field) {
                "create$name" -> return { env -> crud.create(input(env)) }
                "update$name" -> return { env -> crud.update(id(env), env.getArgument<Int>("expectedVersion")!!, input(env)) }
                "delete$name" -> return { env -> crud.delete(id(env), env.getArgument<Int>("expectedVersion")!!) }
                "bulkUpdate$name" -> return { env ->
                    val items = env.getArgument<List<Map<String, Any?>>>("items").orEmpty().map { BulkItemRef(UUID.fromString(it["id"] as String), it["expectedVersion"] as Int) }
                    crud.bulkUpdate(items, input(env))
                }
            }
        }
        return null
    }

    private fun mutation(field: String, builtinErrors: List<String>? = null, handler: (DataFetchingEnvironment) -> Any) = DataFetcher<Any?> { env ->
        val allowed = builtinErrors ?: manifest.operation(field)?.errors.orEmpty()
        try {
            wrap(transaction.run { handler(env) })
        } catch (e: jakarta.persistence.EntityNotFoundException) {
            // A reference to a record that does not exist, touched by a hook or a rule before the flush could report the foreign key.
            val id = Regex("with id '([0-9a-fA-F-]{36})'").find(e.message.orEmpty())?.groupValues?.get(1)
            val path = id?.let { missingReferencePath(env.arguments, it, emptyList()) }?.let { if (it.firstOrNull() == "input") it.drop(1) else it }
            if (path == null || "ValidationFailed" !in allowed) throw e
            errors.map(ValidationFailedException(listOf(Violation(path, "reference.notFound", "the referenced record does not exist")))).also { env.graphQlContext.put(ApiErrorValue.LAST_ERROR_KEY, it) }
        } catch (e: ApiException) {
            if (registry.errorTypeOf(e) in allowed) errors.map(e).also { env.graphQlContext.put(ApiErrorValue.LAST_ERROR_KEY, it) }
            else {
                log.error("Mutation $field threw ${e.javaClass.name}, which is not in its result union; it is reported as INTERNAL_ERROR", e)
                throw IllegalStateException("Unexpected error in $field")
            }
        }
    }

    private fun missingReferencePath(value: Any?, id: String, path: List<String>): List<String>? = when (value) {
        is Map<*, *> -> value.entries.firstNotNullOfOrNull { (k, v) -> missingReferencePath(v, id, path + k.toString()) }
        is List<*> -> value.withIndex().firstNotNullOfOrNull { (i, v) -> missingReferencePath(v, id, path + i.toString()) }
        else -> if (value?.toString() == id && path.lastOrNull()?.endsWith("Id") == true) path else null
    }

    private fun enumTypeName(value: Any): String = value.javaClass.simpleName

    private fun wrap(result: Any): Any = when (result) {
        is Unit -> ScalarValue("Boolean", true)
        is Int -> ScalarValue("Int", result)
        is Long -> ScalarValue("Long", result)
        is Double -> ScalarValue("Float", result)
        is Boolean -> ScalarValue("Boolean", result)
        is String -> ScalarValue("String", result)
        is UUID -> ScalarValue("ID", result)
        is Instant -> ScalarValue("Instant", result)
        is Duration -> ScalarValue("Duration", result)
        is Enum<*> -> ScalarValue(enumTypeName(result), result)
        else -> result
    }
}


/** Maps the exceptions that are not part of a result union to the GraphQL errors the API promises. */
class ApiExceptionResolver : DataFetcherExceptionResolverAdapter() {
    override fun resolveToSingleError(ex: Throwable, env: DataFetchingEnvironment): GraphQLError? {
        if (ex is AccessDeniedException) return error(env, ErrorType.FORBIDDEN, "Forbidden")
        if (ex is AuthenticationException) return error(env, ErrorType.UNAUTHORIZED, "Unauthorized")
        if (ex is BadRequestException) return error(env, ErrorType.BAD_REQUEST, ex.message)
        if (ex is InvalidCursorException) return error(env, ApiErrorType.INVALID_CURSOR, ex.message)
        if (ex is QueryTooComplexException) return error(env, ApiErrorType.QUERY_TOO_COMPLEX, ex.message)
        return null
    }

    private fun error(env: DataFetchingEnvironment, type: graphql.ErrorClassification, message: String?): GraphQLError =
        ApiGraphQlError(message ?: type.toString(), type, env.field.sourceLocation, env.executionStepInfo.path.toList())
}

/** A plain error; graphql-java's builder is self-typed, which the Kotlin compiler cannot resolve. */
internal class ApiGraphQlError(
    private val text: String,
    private val classification: graphql.ErrorClassification,
    private val location: graphql.language.SourceLocation?,
    private val errorPath: List<Any>,
    private val extra: Map<String, Any>? = null,
) : GraphQLError {
    override fun getMessage(): String = text
    override fun getLocations(): List<graphql.language.SourceLocation>? = listOfNotNull(location)
    override fun getErrorType(): graphql.ErrorClassification = classification
    override fun getPath(): List<Any> = errorPath
    override fun getExtensions(): Map<String, Any>? = extra
}

package ru.spliterash.core.graphql

import graphql.schema.DataFetcher
import graphql.schema.DataFetchingEnvironment
import graphql.schema.DataFetchingFieldSelectionSet
import graphql.schema.SelectedField
import graphql.schema.TypeResolver
import org.slf4j.LoggerFactory
import org.springframework.graphql.execution.BatchLoaderRegistry
import org.springframework.graphql.execution.RuntimeWiringConfigurer
import reactor.core.publisher.Mono
import ru.spliterash.core.annotations.ApiException
import ru.spliterash.core.annotations.ValidationFailedException
import ru.spliterash.core.annotations.Violation
import ru.spliterash.core.data.concurrency.MutationTransaction
import ru.spliterash.core.graphql.api.ActionInputMode
import ru.spliterash.core.graphql.api.ActionOperation
import ru.spliterash.core.graphql.api.ApiDescriptor
import ru.spliterash.core.graphql.api.ApiField
import ru.spliterash.core.graphql.api.ApiKind
import ru.spliterash.core.graphql.api.BulkItemRef
import ru.spliterash.core.graphql.api.BulkResult
import ru.spliterash.core.graphql.api.DeletedResult
import ru.spliterash.core.graphql.api.CustomConnection
import ru.spliterash.core.graphql.api.ProxyIds
import ru.spliterash.core.graphql.api.ScalarValue
import ru.spliterash.core.graphql.query.LoadPlan
import ru.spliterash.core.graphql.query.PageArgs
import ru.spliterash.core.graphql.query.PageData
import ru.spliterash.core.graphql.query.QueryEngine
import ru.spliterash.core.security.policy.Access
import ru.spliterash.core.security.policy.AccessPolicy
import ru.spliterash.core.security.policy.PermissionCatalog
import ru.spliterash.core.annotations.EntityPermission
import java.time.Duration
import java.time.Instant
import java.util.UUID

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
    private val catalog: PermissionCatalog,
    private val history: ru.spliterash.core.data.audit.HistoryReader?,
    private val scheduled: () -> ru.spliterash.core.graphql.scheduled.ScheduledOperations?,
    private val runtimeMutations: () -> List<RuntimeMutation>,
    private val subscriptions: EntitySubscriptionEngine,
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
        for (j in registry.jsonByClass.values.filter { it.name in schema.objects }) builder.typeOf(j.name) { t -> j.fields.forEach { f -> @Suppress("UNCHECKED_CAST") t.dataFetcher(f.name, DataFetcher { env -> (f as ApiField<Any>).read(env.getSource<Any>()!!) }) } }

        builder.typeOf("Query") { t ->
            if (manifest.entities.any { it.searchable.isNotEmpty() }) {
                t.dataFetcher("search", DataFetcher { env -> search.search(env.getArgument<String>("query")!!, env.getArgument<List<String>>("types"), env.getArgument<Int>("first") ?: properties.defaultPageSize) })
            }
            t.dataFetcher("whereUsed", DataFetcher { env -> whereUsed(env.getArgument<String>("type")!!, UUID.fromString(env.getArgument<String>("id"))) })
            for (d in registry.entities.values.filter { manifest.entity(it.name)?.meta == null }) {
                t.dataFetcher(d.name.replaceFirstChar { it.lowercase() }, DataFetcher { env -> engine.byId(d as ApiDescriptor<Any>, UUID.fromString(env.getArgument<String>("id"))) })
                t.dataFetcher(plural(d), connectionFetcher(d, null, { policy.requireGrant(Perms.list(d.name)) }))
                if (manifest.entity(d.name)?.audited == true && history != null) {
                    t.dataFetcher(d.name.replaceFirstChar { it.lowercase() } + "History", rootHistoryFetcher(d as ApiDescriptor<Any>))
                }
            }
            for (c in manifest.connections.filter { !it.custom }) {
                val child = registry.entity(c.child)
                val parent = c.parent.replaceFirstChar { it.lowercase() }
                val parentDescriptor = registry.entity(c.parent) as ApiDescriptor<Any>
                // The copy in Query needs the relation grant (if restricted) and a parent the caller can see; the children are filtered by their own read.
                t.dataFetcher(parent + c.name.replaceFirstChar { it.uppercase() }, connectionFetcher(child, c.field!!, { env ->
                    if (c.restricted) policy.requireGrant(Perms.relation(c.parent, c.name))
                    engine.byId(parentDescriptor, UUID.fromString(env.getArgument<String>(parent + "Id"))) ?: throw policy.denied(Perms.read(c.parent))
                }) { env -> UUID.fromString(env.getArgument<String>(parent + "Id")) })
            }
            t.dataFetcher("me", DataFetcher { _ -> me() })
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
                t.dataFetcher(op.field, mutation(op.field, null, registry.actions[op.field]?.transactional ?: true, handler))
            }
            for (m in runtimeMutations()) t.dataFetcher(m.field, mutation(m.field, m.errors) { env -> m.invoke(env) })
            if (scheduled() != null) {
                t.dataFetcher("scheduleOperation", mutation("scheduleOperation", listOf("ValidationFailed")) { env ->
                    val input = env.getArgument<Map<String, Any?>>("input")!!
                    scheduled()!!.schedule(input["runAt"] as Instant, input["document"] as String, input["variables"] as String?)
                })
                t.dataFetcher("cancelScheduledOperation", mutation("cancelScheduledOperation", listOf("NotFound", "VersionConflict", "ValidationFailed")) { env ->
                    val input = env.getArgument<Map<String, Any?>>("input")!!
                    scheduled()!!.cancel(UUID.fromString(input["id"] as String), input["expectedVersion"] as Int?)
                })
            }
        }
        wireEntitySubscriptions(builder)
    }

    @Suppress("UNCHECKED_CAST")
    private fun wireEntitySubscriptions(builder: graphql.schema.idl.RuntimeWiring.Builder) {
        for (d in registry.entities.values.filter { manifest.entity(it.name)?.subscribe == true }) {
            subscriptions.register(d as ApiDescriptor<Any>)
            builder.typeOf("Subscription") { t ->
                t.dataFetcher("on${d.name}", DataFetcher { env -> subscriptions.subscribe(d, env.getArgument<Map<String, Any?>>("filter"), env.getArgument<List<String>>("kinds")) })
            }
            builder.typeOf("${d.name}Event") { t ->
                fun field(name: String, read: (EntityEventValue) -> Any?) = t.dataFetcher(name, DataFetcher { env -> read(env.getSource<EntityEventValue>()!!) })
                field("entity") { it.entity }
                field("id") { it.id }
                field("kind") { it.kind.name }
                field("occurredAt") { it.occurredAt }
                field("version") { it.version }
            }
        }
    }

    /** Who refers to the record: foreign keys and ids in JSON. The caller must be able to read the target; ids are given only for types readable without a condition. */
    @Suppress("UNCHECKED_CAST")
    private fun whereUsed(type: String, id: UUID): List<ru.spliterash.core.annotations.ReferenceGroup> {
        val descriptor = registry.entity(type) as ApiDescriptor<Any>
        policy.requireGrant(Perms.read(type))
        return reads.readOnly {
            // A record the caller cannot see answers like one that does not exist.
            if (policy.isUnconditional(Perms.read(type)) || engine.byId(descriptor, id) != null) groups.find(type, id) else emptyList()
        }
    }

    private fun me() = MeValue(policy.principal().accountId, policy.principal().roles.sorted(), policy.granted().map { (key, access) -> GrantedPermission(key, access is Access.Conditional) }.sortedBy { it.key })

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
                        f.kind == ApiKind.ENTITY -> referenceFetcher(entity, f)
                        f.restricted -> DataFetcher { env -> guardField(entity, f, env); f.read(env.getSource()!!) }
                        else -> DataFetcher { env -> f.read(env.getSource()!!) }
                    },
                )
            }
            for (c in manifest.connections.filter { it.parent == d.name && !it.custom }) {
                t.dataFetcher(c.name, relationFetcher(d.name, c))
                if (manifest.entity(c.child)?.let { it.audited && it.meta == null } == true && history != null) {
                    t.dataFetcher("${c.name}History", relationHistoryFetcher(d.name, c))
                }
            }
            for (c in registry.customConnections.filter { it.parent == d.name }) t.dataFetcher(c.name, customConnectionFetcher(c))
            t.dataFetcher("availablePermissions", DataFetcher { env -> availablePermissions(d.name, env.getSource()!!, env.getArgument<List<String>>("filter")) })
            if (manifest.entity(d.name)?.audited == true && history != null) t.dataFetcher("history", historyFetcher(entity))
        }
    }

    /** A closed field is returned only when the caller's `fields.<name>.read` holds for this entity; a snapshot of the history needs an unconditional one. */
    private fun guardField(owner: ApiDescriptor<Any>, f: ApiField<Any>, env: DataFetchingEnvironment) {
        if (!f.restricted) return
        val source = env.getSource<Any>()!!
        val permission = Perms.fieldRead(owner.name, f.name)
        val snapshots = env.graphQlContext.get<Set<Any>>(HISTORY_SNAPSHOTS)
        if (snapshots != null && snapshots.contains(source)) {
            if (!policy.isUnconditional(permission)) throw policy.denied(permission)
        } else policy.check(permission, org.hibernate.Hibernate.unproxy(source))
    }

    /** The permissions of this caller on one instance: instance-level granted permissions whose condition holds on it, as full keys (`Account.update`). */
    private fun availablePermissions(type: String, source: Any, filter: List<String>?): List<String> {
        val entity = org.hibernate.Hibernate.unproxy(source)
        return catalog.of(type).filter { p ->
            if (!PermissionCatalog.isInstanceLevel(p.operation)) return@filter false
            if (filter != null && p.key !in filter) return@filter false
            @Suppress("UNCHECKED_CAST")
            when (policy.grant(p)) {
                Access.None -> false
                Access.Unconditional -> true
                is Access.Conditional -> policy.allows(p as EntityPermission<Any>, entity)
            }
        }.map { it.key }
    }

    /** `history` of an audited entity: needs the grant on the current state; closed fields of the snapshots need unconditional grants. */
    @Suppress("UNCHECKED_CAST")
    private fun historyFetcher(d: ApiDescriptor<Any>) = DataFetcher<Any?> { env ->
        val source = env.getSource<Any>()!!
        val meta = manifest.entity(d.name)?.meta
        if (meta == null) policy.check(Perms.history(d.name), org.hibernate.Hibernate.unproxy(source))
        // The history of a meta is read with the right to read the history of its holder.
        else {
            val holderId = (org.hibernate.Hibernate.unproxy(source).let { it.javaClass.getMethod("getHolder").invoke(it) } as org.hibernate.proxy.HibernateProxy).hibernateLazyInitializer.identifier as UUID
            val holder = engine.byId(registry.entity(meta.holder) as ApiDescriptor<Any>, holderId) ?: throw policy.denied(Perms.history(meta.holder))
            policy.check(Perms.history(meta.holder), holder)
        }
        val (offset, limit) = historyPage(env)
        recordHistorySnapshots(env, history!!.history(d.entityClass, ProxyIds.idOf(source)!!, offset, limit))
    }

    /** Root `<entity>History(id, offset, limit)` query: supports deleted records and (with unconditional grant) the full entity table feed. */
    @Suppress("UNCHECKED_CAST")
    private fun rootHistoryFetcher(d: ApiDescriptor<Any>) = DataFetcher<Any?> { env ->
        val perm = Perms.history(d.name)
        policy.requireGrant(perm)
        val id = env.getArgument<String>("id")?.let(UUID::fromString)
        val (offset, limit) = historyPage(env)
        val access = policy.grant(perm)
        if (id == null) {
            if (access != Access.Unconditional) throw policy.denied(perm)
            return@DataFetcher recordHistorySnapshots(env, history!!.history(d.entityClass, null, offset, limit))
        }
        if (access is Access.Conditional) {
            // The last state decides for the whole history; for a deleted record it is the one before the deletion.
            val last = engine.byId(d, id) ?: if (policy.evaluableWithoutLoading(perm)) history!!.history(d.entityClass, id, 0, 1).firstOrNull()?.snapshot else null
            policy.check(perm, org.hibernate.Hibernate.unproxy(last ?: throw policy.denied(perm)))
        }
        recordHistorySnapshots(env, history!!.history(d.entityClass, id, offset, limit))
    }

    /** `<Parent>.<connection>History(offset, limit)`: revisions of all children of this parent, including deleted ones. */
    @Suppress("UNCHECKED_CAST")
    private fun relationHistoryFetcher(parentName: String, c: ManifestConnection) = DataFetcher<Any?> { env ->
        if (c.restricted) policy.requireGrant(Perms.relation(parentName, c.name))
        val child = registry.entity(c.child) as ApiDescriptor<Any>
        val perm = Perms.history(child.name)
        policy.requireGrant(perm)
        val parentId = ProxyIds.idOf(env.getSource())!!
        val (offset, limit) = historyPage(env)
        val access = policy.grant(perm)
        if (access is Access.Conditional && !policy.evaluableWithoutLoading(perm)) throw policy.denied(perm)
        fun read(from: Int, size: Int) = history!!.historyByRelation(child.entityClass, c.field!!, parentId, from, size)
        if (access !is Access.Conditional) return@DataFetcher recordHistorySnapshots(env, read(offset, limit))
        // The page is cut from the allowed revisions, so it is never short because of hidden ones.
        val batch = properties.maxPageSize
        val allowed = generateSequence(0) { it + batch }.map { read(it, batch) }.takeWhile { it.isNotEmpty() }.flatten()
            .filter { policy.allows(perm, org.hibernate.Hibernate.unproxy(it.snapshot)) }
        recordHistorySnapshots(env, allowed.drop(offset).take(limit).toList())
    }

    private fun historyPage(env: DataFetchingEnvironment): Pair<Int, Int> {
        val offset = env.getArgument<Int>("offset") ?: 0
        val limit = env.getArgument<Int>("limit") ?: 50.coerceAtMost(properties.maxPageSize)
        if (offset < 0) throw BadRequestException("offset must not be negative")
        if (limit !in 1..properties.maxPageSize) throw BadRequestException("limit must be between 1 and ${properties.maxPageSize}")
        return offset to limit
    }

    private fun <E : Any> recordHistorySnapshots(env: DataFetchingEnvironment, entries: List<ru.spliterash.core.data.audit.HistoryEntry<E>>): List<ru.spliterash.core.data.audit.HistoryEntry<E>> {
        val snapshots = env.graphQlContext.getOrDefault<MutableSet<Any>>(HISTORY_SNAPSHOTS, java.util.Collections.newSetFromMap(java.util.IdentityHashMap()))
        entries.forEach { snapshots += it.snapshot }
        env.graphQlContext.put(HISTORY_SNAPSHOTS, snapshots)
        return entries
    }

    /** A reference is read from the join the query made, or, when it is a proxy that nobody loaded, through a batch loader. */
    private fun referenceFetcher(owner: ApiDescriptor<Any>, f: ApiField<Any>) = DataFetcher<Any?> { env ->
        guardField(owner, f, env)
        val value = f.read(env.getSource()!!) ?: return@DataFetcher null
        val onlyId = env.selectionSet.immediateFields.all { it.name == "id" || it.name == "__typename" }
        if (onlyId) return@DataFetcher value
        // The target's own read right decides, not the owner's. A condition is part of the SQL of the batch loader; a record the
        // query already joined is checked in memory, which refPlan allows only for conditions that need no other row.
        val read = Perms.read(f.typeName)
        val access = policy.grant(read)
        if (access == Access.None) throw policy.denied(read)
        val proxy = value as? org.hibernate.proxy.HibernateProxy
        val loaded = (proxy == null || !proxy.hibernateLazyInitializer.isUninitialized) && (access !is Access.Conditional || policy.evaluableWithoutLoading(read))
        when {
            loaded && access is Access.Conditional -> if (policy.allows(read, org.hibernate.Hibernate.unproxy(value))) value else throw policy.denied(read)
            loaded -> value
            else -> {
                val targetId = if (proxy != null) proxy.hibernateLazyInitializer.identifier as UUID else ProxyIds.idOf(value)!!
                env.getDataLoader<UUID, Any>("entity.${f.typeName}")!!.load(targetId)
                    .thenApply { it ?: if (access is Access.Conditional) throw policy.denied(read) else null }
            }
        }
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
            val read = Perms.read(f.typeName)
            val access = policy.grant(read)
            // A condition that needs other rows cannot be checked on a joined record: such a target goes through the loader.
            if (access == Access.None || (access is Access.Conditional && !policy.evaluableWithoutLoading(read))) continue
            refs[f.name] = refPlan(selected, registry.entity(f.typeName), depth + 1)
        }
        return if (refs.isEmpty()) LoadPlan.NONE else LoadPlan(refs)
    }

    @Suppress("UNCHECKED_CAST")
    private fun connectionFetcher(d: ApiDescriptor<*>, parentAttribute: String?, guard: (DataFetchingEnvironment) -> Unit, parent: ((DataFetchingEnvironment) -> UUID)? = null) = DataFetcher<Any?> { env ->
        guard(env)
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
            if (c.restricted) policy.requireGrant(Perms.relation(parentName, c.name))
            val id = ProxyIds.idOf(env.getSource())!!
            val key = RelationKey(id, env.arguments)
            env.getDataLoader<RelationKey, PageData<Any>>(loader)!!.load(key).thenApply { page -> ConnectionValue({ page }, { 0 }, "$loader#count" to key) }
        }
    }

    /** A custom connection loads the children of a batch of parents itself; here it is gated by the relation grant (if restricted) and paged by offset (`first`, `limit`, `offset`, `after`), without `filter` and `orderBy`. */
    private fun customConnectionFetcher(c: CustomConnection): DataFetcher<Any?> {
        val loader = "custom.${c.parent}.${c.name}"
        loaders.forName<Any, List<Any>>(loader).registerMappedBatchLoader { parents, _ ->
            Mono.fromCallable {
                val byId = c.load(parents.toList())
                parents.associateWith { byId[ProxyIds.idOf(it)] ?: emptyList() }
            }
        }
        return DataFetcher { env ->
            if (c.restricted) policy.requireGrant(Perms.relation(c.parent, c.name))
            val args = PageArgs.of(env.arguments)
            if (args.filter != null || args.orderBy.isNotEmpty() || args.last != null || args.before != null) {
                throw BadRequestException("${c.name} accepts first, limit, offset and after only")
            }
            env.getDataLoader<Any, List<Any>>(loader)!!.load(env.getSource()!!).thenApply { rows ->
                val start: Int = args.offset ?: args.after?.toIntOrNull()?.plus(1) ?: 0
                val size: Int = args.first ?: args.limit ?: properties.defaultPageSize
                val items = rows.drop(start).take(size)
                val hasNext = start + size < rows.size
                ConnectionValue({ PageData(items, items.indices.map { (start + it).toString() }, hasNext, start > 0) }, { rows.size.toLong() })
            }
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
            return { env -> invokeAction(a, env) }
        }
        for ((name, crud) in registry.crud) {
            val input = { env: DataFetchingEnvironment -> (env.getArgument<Map<String, Any?>>("input")).orEmpty() }
            val id = { env: DataFetchingEnvironment -> UUID.fromString(env.getArgument<String>("id")) }
            when (field) {
                "create$name" -> return { env -> crud.create(input(env)) }
                "update$name" -> return { env -> crud.update(id(env), env.getArgument<Int>("expectedVersion"), input(env)) }
                "delete$name" -> return { env ->
                    val raw = input(env)
                    crud.delete(UUID.fromString(raw["id"] as String), raw["expectedVersion"] as Int?, raw - "id" - "expectedVersion")
                }
                "bulkUpdate$name" -> return { env ->
                    val raw = input(env)
                    val items = (raw["items"] as List<Map<String, Any?>>).map { BulkItemRef(UUID.fromString(it["id"] as String), it["expectedVersion"] as Int?) }
                    crud.bulkUpdate(items, (raw["patch"] as? Map<String, Any?>).orEmpty())
                }
            }
        }
        return null
    }

    /** Every mode but RAW is one `input` argument; an entity action carries the id and the version of its entity inside it. */
    private fun invokeAction(a: ActionOperation, env: DataFetchingEnvironment): Any {
        val raw = env.getArgument<Map<String, Any?>>("input").orEmpty()
        val rest = raw - "id" - "expectedVersion"
        return when (a.inputMode) {
            ActionInputMode.NONE -> a.invoke(null, null, emptyMap())
            ActionInputMode.DIRECT_INPUT -> a.invoke(null, null, env.arguments)
            ActionInputMode.WRAPPED -> a.invoke(null, null, raw)
            ActionInputMode.ENTITY_WRAPPED -> a.invoke(UUID.fromString(raw["id"] as String), raw["expectedVersion"] as Int?, rest)
            ActionInputMode.ENTITY_FLATTENED_INPUT -> a.invoke(UUID.fromString(raw["id"] as String), raw["expectedVersion"] as Int?, mapOf("input" to rest))
            ActionInputMode.RAW -> a.invoke(null, env.getArgument("expectedVersion"), env.arguments)
        }
    }

    private fun mutation(field: String, builtinErrors: List<String>? = null, transactional: Boolean = true, handler: (DataFetchingEnvironment) -> Any) = DataFetcher<Any?> { env ->
        val allowed = builtinErrors ?: manifest.operation(field)?.errors.orEmpty()
        try {
            // A non-transactional action opens its own short transactions around slow calls; the runtime must not hold one open for it.
            wrap(if (transactional) transaction.run { handler(env) } else handler(env))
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

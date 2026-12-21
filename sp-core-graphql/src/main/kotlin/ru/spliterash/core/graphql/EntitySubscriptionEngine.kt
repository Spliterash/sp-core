package ru.spliterash.core.graphql

import jakarta.persistence.EntityManager
import jakarta.persistence.EntityNotFoundException
import org.slf4j.LoggerFactory
import reactor.core.publisher.Flux
import ru.spliterash.core.annotations.EntityPermission
import ru.spliterash.core.data.events.ChangeKind
import ru.spliterash.core.data.events.ChangeNotification
import ru.spliterash.core.data.events.EntitySnapshots
import ru.spliterash.core.data.events.LocalEventBus
import ru.spliterash.core.data.events.SubscriptionSources
import ru.spliterash.core.data.read.ReadTransactions
import ru.spliterash.core.graphql.api.ApiDescriptor
import ru.spliterash.core.graphql.api.ApiField
import ru.spliterash.core.graphql.api.ProxyIds
import ru.spliterash.core.graphql.query.QueryEngine
import ru.spliterash.core.security.policy.AccessPolicy
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * The `on<Entity>(filter, kinds)` subscriptions of the entities marked `@Api(subscribe = true)`.
 *
 * A committed change is loaded once per instance, whatever the number of subscribers. The ids a subscriber is limited to, by its
 * `filter` or by the condition of its role (`account.id == $currentAccountId`), route the change to those it can concern; only for
 * them the filter and the rights are evaluated, in memory. A deleted entity is judged by its last state in the same way.
 */
class EntitySubscriptionEngine(
    private val policy: AccessPolicy,
    private val engine: QueryEngine,
    private val registry: () -> ApiRegistry,
    private val bus: () -> LocalEventBus,
    private val sources: () -> SubscriptionSources,
    private val snapshots: () -> EntitySnapshots,
    private val entityManager: EntityManager,
    private val reads: ReadTransactions,
    private val subscriberBuffer: Int,
) {
    private val topics = ConcurrentHashMap<String, SubscriptionTopic>()

    /** Starts the publication of the changes of an entity. */
    internal fun register(descriptor: ApiDescriptor<Any>) = sources().register(entityName(descriptor))

    /** The generated subscription: needs `subscribe` and `read`, whose conditions select the changes. */
    fun subscribe(descriptor: ApiDescriptor<Any>, filter: Map<String, Any?>?, kinds: List<String>?): Flux<EntityEventValue> =
        open(Perms.subscribe(descriptor.name), descriptor, filter, kinds?.map(ChangeKind::valueOf)?.toSet() ?: ALL)

    /** For a handler of an `@ApiSubscription`: the created and changed entities of [type] the caller may read; [permission] is needed to open it. */
    @Suppress("UNCHECKED_CAST")
    fun <E : Any> changes(permission: EntityPermission<E>, type: Class<E>, filter: Map<String, Any?>? = null): Flux<E> =
        open(permission, registry().entityByClass.getValue(type) as ApiDescriptor<Any>, filter, setOf(ChangeKind.CREATED, ChangeKind.UPDATED)).map { it.entity as E }

    @Suppress("UNCHECKED_CAST")
    private fun open(permission: EntityPermission<*>, descriptor: ApiDescriptor<Any>, filter: Map<String, Any?>?, kinds: Set<ChangeKind>): Flux<EntityEventValue> {
        val name = descriptor.name
        check(registry().manifest.entity(name)?.subscribe == true) { "$name has no subscriptions: mark it @Api(subscribe = true)" }
        val rights = listOf(permission as EntityPermission<Any>, Perms.read(name))
        rights.forEach(policy::requireGrant)
        val matcher = filter?.takeIf { it.isNotEmpty() }?.let { engine.matcher(descriptor, it) }
        val caller = policy.forPrincipal(policy.principal())
        val own = caller.principal().accountId?.let { id -> rights.firstNotNullOfOrNull(caller::ownerPath)?.let { it to setOf(id) } }
        val route = own ?: matcher?.ids?.entries?.firstOrNull()?.toPair()
        val unrestricted = matcher == null && rights.all(caller::isUnconditional)
        return Flux.defer {
            val subscriber = EntitySubscriber(name, kinds, route?.first, route?.second.orEmpty(), unrestricted, subscriberBuffer) { entity ->
                (matcher == null || matcher.matches(entity)) && rights.all { caller.allows(it, entity) }
            }
            val topic = topics.computeIfAbsent(name) { connect(descriptor) }
            topic.add(subscriber)
            subscriber.events.doFinally { topic.remove(subscriber) }
        }
    }

    private fun connect(descriptor: ApiDescriptor<Any>): SubscriptionTopic {
        val topic = SubscriptionTopic(descriptor)
        bus().subscribe(ChangeNotification.entityTopic(entityName(descriptor))).subscribe({ dispatch(topic, it) }, { lost(topic, it) })
        return topic
    }

    // The changes are published under the JPA name, which differs from the API name of `@Api(name = ...)`.
    private fun entityName(descriptor: ApiDescriptor<*>): String = entityManager.metamodel.entity(descriptor.entityClass).name

    private fun lost(topic: SubscriptionTopic, cause: Throwable) {
        log.error("Changes of {} were lost, its subscriptions are ended", topic.descriptor.name, cause)
        topics.remove(topic.descriptor.name, topic)
        topic.close()
    }

    private fun dispatch(topic: SubscriptionTopic, event: ChangeNotification) {
        val id = event.entityId ?: return
        if (topic.isEmpty()) return
        try {
            // The primary: a replica may not have the change yet. What is lazy is loaded once for all subscribers of this change.
            val (entity, receivers) = reads.forcePrimary {
                val entity = load(topic.descriptor, id, event)
                entity to topic.candidates { path -> entity?.let { idAt(topic.descriptor, it, path) } }.filter { wants(it, event.kind, entity) }
            }
            if (entity == null && event.kind != ChangeKind.DELETED) return
            val value = EntityEventValue(entity, id, event.kind, event.occurredAt, event.version?.toInt())
            // After the transaction: the entity is detached and only read from now on.
            receivers.forEach { it.send(value) }
        } catch (e: Exception) {
            lost(topic, e)
        }
    }

    private fun load(descriptor: ApiDescriptor<Any>, id: UUID, event: ChangeNotification): Any? =
        if (event.kind == ChangeKind.DELETED) event.data?.let { snapshots().restore(descriptor.entityClass, id, it) }
        else entityManager.find(descriptor.entityClass, id)

    // A condition that fails to evaluate is a denial for that subscriber, not the end of the others.
    private fun wants(subscriber: EntitySubscriber, kind: ChangeKind, entity: Any?): Boolean = try {
        subscriber.wants(kind, entity)
    } catch (e: RuntimeException) {
        log.error("The condition of a subscription could not be evaluated", e)
        false
    }

    @Suppress("UNCHECKED_CAST")
    private fun idAt(descriptor: ApiDescriptor<*>, entity: Any, path: List<String>): UUID? {
        var current = entity
        var d = descriptor
        for (name in path.dropLast(1)) {
            val field = d.field(name) as ApiField<Any>
            current = try {
                field.read(current)
            } catch (_: EntityNotFoundException) {
                null
            } ?: return null
            d = registry().entity(field.typeName)
        }
        return if (path.last() == "id") ProxyIds.idOf(current) else (d.field(path.last()) as ApiField<Any>).read(current) as UUID?
    }

    private companion object {
        val log = LoggerFactory.getLogger(EntitySubscriptionEngine::class.java)
        val ALL = setOf(ChangeKind.CREATED, ChangeKind.UPDATED, ChangeKind.DELETED)
    }
}

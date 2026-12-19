package ru.spliterash.core.graphql

import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.core.context.SecurityContextImpl
import reactor.core.publisher.Flux
import ru.spliterash.core.annotations.EntityPermission
import ru.spliterash.core.data.events.ChangeKind
import ru.spliterash.core.data.events.ChangeNotification
import ru.spliterash.core.data.events.LocalEventBus
import ru.spliterash.core.data.events.SubscriptionSources
import ru.spliterash.core.graphql.api.ApiDescriptor
import ru.spliterash.core.graphql.query.QueryEngine
import ru.spliterash.core.graphql.scheduled.OperationAuthor
import ru.spliterash.core.security.policy.AccessPolicy
import ru.spliterash.core.security.principal.PrincipalAuthentication
import ru.spliterash.core.security.principal.SecurityContexts

/** Who runs a scheduled operation, when the security module is there: the account of the caller, with the roles it has at run time. */
class SecurityOperationAuthor(private val contexts: SecurityContexts) : OperationAuthor {
    override fun current() = ru.spliterash.core.security.principal.CurrentPrincipal.get().accountId

    override fun <T> runAs(accountId: java.util.UUID?, block: () -> T): T = contexts.runAs(accountId, block)
}

/**
 * The part of a subscription that is about rights. The subscription needs its `subscriptions.<name>` grant when it opens; every
 * event is delivered only if the entity it names can be read by the subscriber at that moment, so a subscriber never learns of a
 * record it cannot see (the event carries no data, the entity is read again with the subscriber's rights).
 */
class SubscriptionGuard(
    private val policy: AccessPolicy,
    private val engine: QueryEngine,
    private val registry: () -> ApiRegistry,
    private val bus: () -> LocalEventBus,
    private val sources: () -> SubscriptionSources,
) {
    /** The entities of [type] that change, as the caller of this method may read them. Call it from the subscription handler. */
    @Suppress("UNCHECKED_CAST")
    fun <E : Any> changes(permission: EntityPermission<E>, type: Class<E>): Flux<E> {
        policy.requireGrant(permission)
        val descriptor = registry().entityByClass.getValue(type) as ApiDescriptor<E>
        sources().register(descriptor.name)
        val subscriber = policy.principal()
        return bus().subscribe(ChangeNotification.entityTopic(descriptor.name))
            .filter { it.kind != ChangeKind.DELETED && it.entityId != null }
            .concatMap { event -> readAs(subscriber, descriptor, event.entityId!!)?.let { Flux.just(it) } ?: Flux.empty() }
    }

    private fun <E : Any> readAs(subscriber: ru.spliterash.core.security.principal.SecurityPrincipal, descriptor: ApiDescriptor<E>, id: java.util.UUID): E? {
        val previous = SecurityContextHolder.getContext()
        SecurityContextHolder.setContext(SecurityContextImpl(PrincipalAuthentication(subscriber)))
        try {
            return engine.byId(descriptor, id)
        } finally {
            SecurityContextHolder.setContext(previous)
        }
    }
}

package ru.spliterash.core.security.policy

import ru.spliterash.core.security.principal.SecurityPrincipal
import java.time.Instant
import java.util.UUID

/** What the evaluation of a condition needs besides the entity. */
class EvalContext(
    val accountId: UUID?,
    val now: Instant,
    val accessor: EntityAccessor,
    val principal: SecurityPrincipal = if (accountId == null) SecurityPrincipal.ANONYMOUS else SecurityPrincipal(accountId, null, emptySet()),
    val predicates: SecurityPredicateRegistry = SecurityPredicateRegistry.EMPTY,
)

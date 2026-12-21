package ru.spliterash.core.graphql

import ru.spliterash.core.graphql.scheduled.OperationAuthor
import ru.spliterash.core.security.principal.SecurityContexts

/** Who runs a scheduled operation, when the security module is there: the account of the caller, with the roles it has at run time. */
class SecurityOperationAuthor(private val contexts: SecurityContexts) : OperationAuthor {
    override fun current() = ru.spliterash.core.security.principal.CurrentPrincipal.get().accountId

    override fun <T> runAs(accountId: java.util.UUID?, block: () -> T): T = contexts.runAs(accountId, block)
}

package ru.spliterash.core.graphql.scheduled

import java.util.UUID

/** The author when no security module is in use: nobody, and no rights to switch. */
object AnonymousAuthor : OperationAuthor {
    override fun current(): UUID? = null
    override fun <T> runAs(accountId: UUID?, block: () -> T): T = block()
}

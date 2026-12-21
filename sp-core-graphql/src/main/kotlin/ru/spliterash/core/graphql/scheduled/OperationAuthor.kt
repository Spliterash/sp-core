package ru.spliterash.core.graphql.scheduled

import java.util.UUID

/**
 * Who runs a scheduled operation. The author is the account that scheduled it; when the operation is due, its rights are
 * loaded for that account again, so a right revoked in between makes the operation fail.
 */
interface OperationAuthor {
    /** The account of the current caller, or null. */
    fun current(): UUID?

    /** Runs [block] with the rights of [accountId]. */
    fun <T> runAs(accountId: UUID?, block: () -> T): T
}

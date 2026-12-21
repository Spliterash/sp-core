package ru.spliterash.core.security.principal

import java.util.UUID

/** Who calls: the account, if any, and the role names that decide the permissions. The permissions themselves are not stored here. */
data class SecurityPrincipal(val accountId: UUID?, val name: String?, val roles: Set<String>) {
    val anonymous: Boolean get() = accountId == null

    companion object {
        val ANONYMOUS = SecurityPrincipal(null, null, emptySet())
    }
}

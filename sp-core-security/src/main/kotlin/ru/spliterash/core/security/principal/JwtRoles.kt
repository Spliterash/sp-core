package ru.spliterash.core.security.principal

import org.springframework.security.oauth2.jwt.Jwt

/** The roles of a Keycloak-shaped token: `realm_access.roles` and `resource_access.<client>.roles` of the listed clients. */
object JwtRoles {
    fun of(jwt: Jwt, clients: Collection<String> = emptyList()): Set<String> {
        val roles = LinkedHashSet<String>()
        fun add(claim: Any?) = ((claim as? Map<*, *>)?.get("roles") as? Collection<*>)?.forEach { roles += it.toString() }
        add(jwt.claims["realm_access"])
        val resources = jwt.claims["resource_access"] as? Map<*, *>
        for (client in clients) add(resources?.get(client))
        return roles
    }
}

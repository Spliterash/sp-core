package ru.spliterash.core.keycloak

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * `sp-core.keycloak.*`. The tokens are verified against `spring.security.oauth2.resourceserver.jwt.issuer-uri`; [audience] is
 * required in their `aud` when set; [roleClients] are the Keycloak clients whose roles (`resource_access.<client>.roles`) count besides
 * the realm roles.
 */
@ConfigurationProperties("sp-core.keycloak")
class KeycloakProperties {
    var audience: String? = null
    var roleClients: List<String> = emptyList()
    var admin: Admin = Admin()

    /** The Admin API client exists only when [clientId] is set. */
    class Admin {
        var baseUrl: String? = null
        var realm: String? = null
        var clientId: String? = null
        var clientSecret: String? = null

        /** The scopes of the token request, separated by spaces: needed when the admin roles are in an optional client scope. */
        var scope: String? = null
        var connectTimeout: Duration = Duration.ofSeconds(2)
        var readTimeout: Duration = Duration.ofSeconds(5)
    }
}

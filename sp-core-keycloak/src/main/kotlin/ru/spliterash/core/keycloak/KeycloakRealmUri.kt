package ru.spliterash.core.keycloak

/** Splits a Keycloak realm URL (`https://auth.example/realms/myrealm`) into its server base URL and realm name. */
internal object KeycloakRealmUri {
    private const val MARKER = "/realms/"

    fun parse(uri: String): Pair<String, String> {
        val trimmed = uri.trimEnd('/')
        val idx = trimmed.indexOf(MARKER)
        require(idx > 0) { "Cannot derive Keycloak base-url and realm from '$uri': expected '$MARKER<realm>' segment" }
        val baseUrl = trimmed.substring(0, idx)
        val realm = trimmed.substring(idx + MARKER.length).substringBefore('/')
        require(realm.isNotBlank()) { "Cannot derive Keycloak realm from '$uri': realm segment is empty" }
        return baseUrl to realm
    }
}

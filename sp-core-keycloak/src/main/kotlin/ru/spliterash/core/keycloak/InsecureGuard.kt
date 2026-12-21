package ru.spliterash.core.keycloak

import org.springframework.boot.EnvironmentPostProcessor
import org.springframework.boot.SpringApplication
import org.springframework.core.env.ConfigurableEnvironment

/**
 * `app.insecure=true` switches the signature check of tokens off. It must never reach production, so the application does not start
 * with it unless a development profile (`dev` or `local`) is active and `prod` is not; this runs before any bean, the data source or the port.
 */
class InsecureGuard : EnvironmentPostProcessor {
    override fun postProcessEnvironment(environment: ConfigurableEnvironment, application: SpringApplication) {
        if (!environment.getProperty(PROPERTY, Boolean::class.java, false)) return
        val profiles = environment.activeProfiles.toSet()
        check(profiles.any { it in DEVELOPMENT } && PRODUCTION !in profiles) {
            "app.insecure=true disables the verification of tokens and is allowed only in the profiles " + DEVELOPMENT.joinToString() + " without $PRODUCTION" +
                " (active: " + (profiles.ifEmpty { setOf("none") }).joinToString() + "): remove the property or activate a development profile"
        }
    }

    companion object {
        const val PROPERTY = "app.insecure"
        val DEVELOPMENT = setOf("dev", "local")
        private const val PRODUCTION = "prod"
    }
}

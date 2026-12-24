package ru.spliterash.core.data.config

import org.springframework.boot.EnvironmentPostProcessor
import org.springframework.boot.SpringApplication
import org.springframework.core.env.ConfigurableEnvironment
import org.springframework.core.env.MapPropertySource

/**
 * Defaults every sp-core application wants; an application overrides any of them in its own configuration
 * (the source is added with the lowest priority).
 */
class SpCoreDefaultsPostProcessor : EnvironmentPostProcessor {
    override fun postProcessEnvironment(environment: ConfigurableEnvironment, application: SpringApplication) {
        if (environment.propertySources.contains(NAME)) return
        environment.propertySources.addLast(MapPropertySource(NAME, DEFAULTS))
    }

    companion object {
        const val NAME = "spCoreDefaults"

        val DEFAULTS: Map<String, Any> = mapOf(
            // The whole GraphQL request never runs in one session: batches have their own short transactions.
            "spring.jpa.open-in-view" to false,
            "spring.jpa.database-platform" to SpCoreHibernateSettings.DIALECT,
            "spring.jpa.hibernate.ddl-auto" to "validate",
            "spring.jpa.hibernate.naming.physical-strategy" to SpCoreHibernateSettings.NAMING,
            "spring.jpa.hibernate.naming.implicit-strategy" to SpCoreHibernateSettings.IMPLICIT_NAMING,
            "spring.flyway.schemas" to "public,history",
            "db-scheduler.polling-strategy" to "lock_and_fetch",
            // An overdue task must not run before every bean is ready, e.g. before the state machines are attached.
            "db-scheduler.delay-startup-until-context-ready" to true,
            // The schema is the assembled META-INF/sp-core/schema.graphqls; the graphql/ fragments of the project and of the modules are its input, not a second schema.
            "spring.graphql.schema.locations" to "classpath:META-INF/sp-core/fragments/",
            // Lettuce waits 60 s by default; a dead Redis must not stall event publishing for that long.
            "spring.data.redis.timeout" to "2s",
        ) + SpCoreHibernateSettings.SCHEMA.mapKeys { (key, _) -> "spring.jpa.properties.$key" }
    }
}

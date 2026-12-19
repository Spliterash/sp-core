package ru.spliterash.core.observability

import org.springframework.boot.EnvironmentPostProcessor
import org.springframework.boot.SpringApplication
import org.springframework.core.env.ConfigurableEnvironment
import org.springframework.core.env.MapPropertySource

/**
 * The observability defaults of an sp-core application; its own configuration overrides any of them (the source has the
 * lowest priority). The profile `dev` keeps the plain text log.
 */
class ObservabilityDefaults : EnvironmentPostProcessor {
    override fun postProcessEnvironment(environment: ConfigurableEnvironment, application: SpringApplication) {
        if (environment.propertySources.contains(NAME)) return
        val defaults = LinkedHashMap(DEFAULTS)
        if (!environment.activeProfiles.contains("dev")) defaults["logging.structured.format.console"] = "ecs"
        environment.propertySources.addLast(MapPropertySource(NAME, defaults))
    }

    companion object {
        const val NAME = "spCoreObservabilityDefaults"

        // region:defaults
        val DEFAULTS: Map<String, Any> = mapOf(
            // The probes and the metrics only on the service port, without authentication; every other endpoint is off until the application turns it on.
            "management.server.port" to 8081,
            "management.endpoints.web.exposure.include" to "health,prometheus",
            "management.endpoint.health.probes.enabled" to true,
            // Prometheus pulls (vmagent); nothing is pushed to an OTLP collector unless the application gives its address.
            "management.otlp.metrics.export.enabled" to false,
            "management.metrics.distribution.percentiles-histogram.graphql.request" to true,
            // The statistics of Hibernate become metrics; a query slower than the threshold is logged by Hibernate, without the values of the parameters.
            "spring.jpa.properties.hibernate.generate_statistics" to true,
            "spring.jpa.properties.hibernate.log_slow_query" to 200,
            // The ECS format of Boot writes the MDC keys of the tracer as they are; the standard names are trace.id and span.id.
            "logging.structured.json.rename.traceId" to "trace.id",
            "logging.structured.json.rename.spanId" to "span.id",
        )
        // endregion:defaults
    }
}

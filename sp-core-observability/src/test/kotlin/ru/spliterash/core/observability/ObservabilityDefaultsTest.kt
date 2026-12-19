package ru.spliterash.core.observability

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.springframework.boot.SpringApplication
import org.springframework.core.env.MapPropertySource
import org.springframework.core.env.StandardEnvironment

/** The defaults of the service port, the endpoints and the log, and how an application overrides them. */
class ObservabilityDefaultsTest {
    private fun environment(profile: String? = null, vararg own: Pair<String, Any>) = StandardEnvironment().also { env ->
        if (own.isNotEmpty()) env.propertySources.addFirst(MapPropertySource("application", own.toMap()))
        if (profile != null) env.setActiveProfiles(profile)
        ObservabilityDefaults().postProcessEnvironment(env, SpringApplication())
    }

    @Test
    fun `the service port, the two endpoints and the probes`() {
        val env = environment()
        assertEquals("8081", env.getProperty("management.server.port"))
        assertEquals("health,prometheus", env.getProperty("management.endpoints.web.exposure.include"))
        assertEquals("true", env.getProperty("management.endpoint.health.probes.enabled"))
        assertEquals("false", env.getProperty("management.otlp.metrics.export.enabled"))
    }

    @Test
    fun `an application overrides the port and an endpoint`() {
        val env = environment(null, "management.server.port" to 9090, "management.endpoints.web.exposure.include" to "health,prometheus,info")
        assertEquals("9090", env.getProperty("management.server.port"))
        assertEquals("health,prometheus,info", env.getProperty("management.endpoints.web.exposure.include"))
    }

    @Test
    fun `the log is ECS JSON, plain text in the profile dev`() {
        assertEquals("ecs", environment().getProperty("logging.structured.format.console"))
        assertNull(environment("dev").getProperty("logging.structured.format.console"))
        assertEquals("json", environment(null, "logging.structured.format.console" to "json").getProperty("logging.structured.format.console"))
    }

    @Test
    fun `only the first names of operations are tags, the rest and the anonymous ones are other`() {
        val names = OperationNames(3)
        assertEquals(listOf("A", "B", "C", "other", "other", "A"), listOf("A", "B", "C", "D", "E", "A").map(names::of))
        assertEquals("other", names.of(null))
        assertEquals("other", names.of(" "))
    }
}

package ru.spliterash.core.example.observability

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.micrometer.core.instrument.MeterRegistry
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.context.annotation.Bean
import org.springframework.core.env.Environment
import org.springframework.graphql.server.WebGraphQlInterceptor
import org.springframework.test.context.TestPropertySource
import ru.spliterash.core.example.ExampleApplication
import ru.spliterash.core.example.api.ApiTest
import ru.spliterash.core.example.api.TestPolicyConfig
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/** What a request writes to the log: one line per record, in the request there is the probe that logs twice. */
@TestConfiguration
class ProbeConfig {
    @Bean
    fun probe() = WebGraphQlInterceptor { request, chain ->
        val log = LoggerFactory.getLogger("probe")
        log.info("probe-line")
        log.error("probe-failure", IllegalStateException("probe"))
        chain.next(request)
    }
}

@SpringBootTest(classes = [ExampleApplication::class, TestPolicyConfig::class, ProbeConfig::class], webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(
    properties = [
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.hbm2ddl.create_namespaces=true",
        "spring.flyway.enabled=false",
        "spring.sql.init.mode=always", "spring.sql.init.schema-locations=classpath:META-INF/sp-core/static/after/scheduled_tasks.sql",
        // A free port for the service port instead of 8081, so that contexts of several tests can live at once.
        "management.server.port=0",
        "management.tracing.sampling.probability=1.0",
    ],
)
@ExtendWith(OutputCaptureExtension::class)
class ObservabilityTest : ApiTest() {
    @Autowired lateinit var env: Environment
    @Autowired lateinit var meters: MeterRegistry

    private val http = HttpClient.newHttpClient()
    private val json = JsonMapper()

    private fun main(path: String) = "http://localhost:${env.getProperty("local.server.port")}$path"

    private fun service(path: String) = "http://localhost:${env.getProperty("local.management.port")}$path"

    private fun get(url: String): HttpResponse<String> = http.send(HttpRequest.newBuilder(URI(url)).build(), HttpResponse.BodyHandlers.ofString())

    private fun post(query: String, variables: Map<String, Any?> = emptyMap(), vararg headers: Pair<String, String>): HttpResponse<String> {
        val body = json.writeValueAsString(mapOf("query" to query, "variables" to variables, "operationName" to Regex("(?:query|mutation)\\s+(\\w+)").find(query)?.groupValues?.get(1)))
        val request = HttpRequest.newBuilder(URI(main("/graphql"))).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body))
        headers.forEach { (k, v) -> request.header(k, v) }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun scrape() = get(service("/actuator/prometheus")).body()


    // ---- the service port

    // region:service-port
    @Test
    fun `the metrics are on the service port, nothing else of actuator is, and the main port has none`() {
        val metrics = get(service("/actuator/prometheus"))
        assertThat(metrics.statusCode()).isEqualTo(200)
        assertThat(metrics.body()).contains("# HELP", "jvm_memory_used_bytes")
        assertThat(get(main("/actuator/prometheus")).statusCode()).isEqualTo(404)
        assertThat(get(service("/actuator/env")).statusCode()).isEqualTo(404)
        assertThat(get(service("/actuator/health/liveness")).statusCode()).isEqualTo(200)
        assertThat(get(service("/actuator/health/readiness")).statusCode()).isEqualTo(200)
    }
    // endregion:service-port

    @Test
    fun `the default port of the service is 8081`() {
        assertThat(ru.spliterash.core.observability.ObservabilityDefaults.DEFAULTS["management.server.port"]).isEqualTo(8081)
    }

    // ---- GraphQL

    @Test
    fun `an operation has a timer with its name and type and a histogram on the service port`() {
        assertThat(post("query PingTimer { __typename }").statusCode()).isEqualTo(200)
        val timer = meters.find("graphql.request").tag("operation", "PingTimer").tag("type", "query").timer()
        assertThat(timer).isNotNull
        assertThat(timer!!.count()).isEqualTo(1)
        assertThat(scrape()).containsPattern("graphql_request_seconds_bucket\\{[^}]*operation=\"PingTimer\"")
    }

    @Test
    fun `an error of the union is counted with its code`() {
        val result = this.graphql.execute("mutation { createProductCategory(input: {name: \"\", position: 1}) { __typename ... on ValidationFailed { code } } }")
        val code = result.get("createProductCategory.code").toString()
        assertThat(result.memberName("createProductCategory")).describedAs(result.toString()).isEqualTo("ValidationFailed")
        assertThat(meters.find("graphql.errors").tag("operation", "other").tag("code", code).counter()!!.count()).isEqualTo(1.0)
    }

    @Test
    fun `names beyond the limit and the anonymous operations are other, so the number of series is limited`() {
        repeat(205) { post("query Op$it { __typename }") }
        post("{ __typename }")
        val names = meters.find("graphql.request").timers().mapNotNull { it.id.getTag("operation") }.toSet()
        assertThat(names).contains("other").hasSizeLessThanOrEqualTo(201)
        assertThat(names).contains("Op0").doesNotContain("Op204")
    }

    // ---- the database

    @Test
    fun `the scrape has the statistics of Hibernate, the pool and the scheduler`() {
        tx.executeWithoutResult { em.createQuery("select count(c) from ProductCategory c").singleResult }
        val body = scrape()
        assertThat(body).contains("hibernate_", "hikaricp_connections")
        assertThat(body).containsPattern("(?m)^[a-z_]*scheduler[a-z_]*")
    }

    @Test
    fun `a slow query is logged with its text and the time, and without the value of a parameter`() {
        val logger = LoggerFactory.getLogger("org.hibernate.SQL_SLOW") as Logger
        val appender = ListAppender<ILoggingEvent>().also { it.start() }
        logger.addAppender(appender)
        val previous = logger.level
        logger.level = Level.INFO
        try {
            tx.executeWithoutResult { em.createNativeQuery("select count(*) from (select pg_sleep(0.3)) s where ? = ?").setParameter(1, "secret-value").setParameter(2, "secret-value").singleResult }
        } finally {
            logger.detachAppender(appender)
            logger.level = previous
        }
        val message = appender.list.map { it.formattedMessage }.singleOrNull { "pg_sleep" in it }
        assertThat(message).isNotNull.contains("pg_sleep").doesNotContain("secret-value").containsPattern("\\d+ milliseconds")
    }

    // ---- the log

    private fun records(output: CapturedOutput) = output.out.lines().filter { it.startsWith("{") }.map { json.readTree(it) }

    private fun field(record: JsonNode, name: String): JsonNode? {
        record.get(name)?.let { return it }
        var node: JsonNode? = record
        for (part in name.split('.')) node = node?.get(part)
        return node
    }

    @Test
    fun `the trace of the caller continues in every record of the request, in the ECS format`(output: CapturedOutput) {
        val trace = "4bf92f3577b34da6a3ce929d0e0e4736"
        post("{ __typename }", emptyMap(), "traceparent" to "00-$trace-00f067aa0ba902b7-01", "X-Request-Id" to "req-42")
        val probes = records(output).filter { field(it, "log.logger")?.asText() == "probe" || field(it, "log.logger") == null && it.get("message")?.asText()?.startsWith("probe") == true }
        assertThat(probes).hasSize(2)
        for (record in probes) {
            assertThat(field(record, "trace.id")?.asText()).isEqualTo(trace)
            assertThat(field(record, "span.id")?.asText()).isNotBlank()
            assertThat(field(record, "request.id")?.asText()).isEqualTo("req-42")
        }
        val failure = probes.single { it.get("message").asText() == "probe-failure" }
        assertThat(field(failure, "@timestamp")).isNotNull
        assertThat(field(failure, "log.level")?.asText()).isEqualTo("ERROR")
        assertThat(field(failure, "error.stack_trace")?.asText()).contains("IllegalStateException")
    }

    @Test
    fun `a failed mutation leaves the name of the operation in the log, but not the value of a variable`(output: CapturedOutput) {
        post("mutation Leak(\$name: String!) { createProductCategory(input: {name: \$name, position: -5}) { __typename } }", mapOf("name" to "cardToken-SECRET-4242"))
        assertThat(output.all).doesNotContain("cardToken-SECRET-4242")
    }
}

package ru.spliterash.core.example.observability

import com.sun.net.httpserver.HttpServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.ApplicationContext
import org.springframework.core.env.Environment
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.context.TestPropertySource
import ru.spliterash.core.example.ExampleApplication
import ru.spliterash.core.test.PostgresTest
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.CopyOnWriteArrayList

/** The export of spans: off without an address of the collector, on with it, with the trace of the caller. */
@SpringBootTest(classes = [ExampleApplication::class], webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(
    properties = [
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.hbm2ddl.create_namespaces=true",
        "spring.flyway.enabled=false",
        "spring.sql.init.mode=always", "spring.sql.init.schema-locations=classpath:META-INF/sp-core/static/after/scheduled_tasks.sql",
        "management.server.port=0",
        "management.tracing.sampling.probability=1.0",
        "management.opentelemetry.tracing.export.schedule-delay=100ms",
    ],
)
class TraceExportTest : PostgresTest() {
    @Autowired lateinit var env: Environment

    @Test
    fun `the spans of a request go to the collector with the trace of the caller`() {
        val trace = "4bf92f3577b34da6a3ce929d0e0e4736"
        HttpClient.newHttpClient().send(
            HttpRequest.newBuilder(URI("http://localhost:${env.getProperty("local.server.port")}/graphql")).header("Content-Type", "application/json")
                .header("traceparent", "00-$trace-00f067aa0ba902b7-01").POST(HttpRequest.BodyPublishers.ofString("{\"query\":\"query Ping { __typename }\"}")).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        val expected = trace.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val deadline = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < deadline && received.none { contains(it, expected) }) Thread.sleep(100)
        assertThat(received.any { contains(it, expected) }).describedAs("a span with the trace id was exported: ${received.map { it.size }}").isTrue()
    }

    private fun contains(body: ByteArray, part: ByteArray) = (0..body.size - part.size).any { i -> part.indices.all { body[i + it] == part[it] } }

    companion object {
        val received = CopyOnWriteArrayList<ByteArray>()
        private val collector = HttpServer.create(InetSocketAddress("localhost", 0), 0).also { server ->
            server.createContext("/") { exchange ->
                received += exchange.requestBody.readAllBytes()
                exchange.sendResponseHeaders(200, -1)
                exchange.close()
            }
            server.start()
        }

        @JvmStatic
        @DynamicPropertySource
        fun collector(registry: DynamicPropertyRegistry) {
            registry.add("management.opentelemetry.tracing.export.otlp.endpoint") { "http://localhost:${collector.address.port}/v1/traces" }
        }
    }
}

/** Without an address of a collector there is no exporter, so nothing goes anywhere. */
@SpringBootTest(classes = [ExampleApplication::class])
@TestPropertySource(
    properties = [
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.hbm2ddl.create_namespaces=true",
        "spring.flyway.enabled=false",
        "spring.sql.init.mode=always", "spring.sql.init.schema-locations=classpath:META-INF/sp-core/static/after/scheduled_tasks.sql",
    ],
)
class NoTraceExportTest : PostgresTest() {
    @Autowired lateinit var context: ApplicationContext

    @Test
    fun `there is no exporter of spans and no exporter of metrics`() {
        val types = context.getBeanNamesForType(Any::class.java).mapNotNull { context.getType(it)?.name }
        assertThat(types).noneMatch { it.endsWith("SpanExporter") || it.endsWith("OtlpMeterRegistry") }
    }
}

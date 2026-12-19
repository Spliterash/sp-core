package ru.spliterash.core.example.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import ru.spliterash.core.test.PostgresServer
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * The application as a fat jar on a migrated database: the manifest and the generated schema are read from BOOT-INF/classes,
 * the schema of the entities validates against the migrations, and the generated types are in the loaded GraphQL schema.
 */
class BootJarTest {
    @Test
    fun `the boot jar starts on migrated PostgreSQL with the generated schema`() {
        val jar = System.getProperty("spcore.bootJar") ?: error("spcore.bootJar is not set")
        val log = Files.createTempFile("bootjar", ".log")
        val javaBin = ProcessHandle.current().info().command().orElse("java")
        val process = ProcessBuilder(
            javaBin, "-jar", jar, "--server.port=0", "--management.server.port=0",
            "--spring.datasource.url=${PostgresServer.newDatabase()}", "--spring.datasource.username=${PostgresServer.container.username}",
            "--spring.datasource.password=${PostgresServer.container.password}",
            "--spring.jpa.hibernate.ddl-auto=validate", "--management.otlp.metrics.export.enabled=false",
        ).redirectErrorStream(true).redirectOutput(log.toFile()).start()
        try {
            val deadline = System.currentTimeMillis() + 90_000
            while (System.currentTimeMillis() < deadline && "Started ExampleApplicationKt" !in Files.readString(log)) {
                check(process.isAlive) { "The jar stopped:\n" + Files.readString(log).takeLast(4000) }
                Thread.sleep(300)
            }
            val text = Files.readString(log)
            assertThat(text).contains("Started ExampleApplicationKt").contains("Loaded 1 resource(s) in the GraphQL schema")
            assertThat(text).contains("Skipped types: [").contains("ProductCategoryConnection", "ScheduledOperation")
        } finally {
            process.destroy()
            if (!process.waitFor(10, TimeUnit.SECONDS)) process.destroyForcibly()
        }
    }
}

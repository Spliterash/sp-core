package ru.spliterash.core.gradle.migration

import org.gradle.api.GradleException
import org.testcontainers.DockerClientFactory
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Network
import org.testcontainers.containers.output.OutputFrame
import org.testcontainers.containers.startupcheck.OneShotStartupCheckStrategy
import org.testcontainers.images.builder.ImageFromDockerfile
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import org.testcontainers.utility.MountableFile
import java.io.File
import java.nio.file.Files
import java.time.Duration

/** How `pg-schema-diff` is run: the pinned image built from its sources, or a CLI binary that is already installed. */
internal sealed interface PgSchemaDiffTool {
    data object Docker : PgSchemaDiffTool
    data class Binary(val file: File) : PgSchemaDiffTool
}

/** Result of one `pg-schema-diff plan`: the SQL on stdout (empty when the schemas are equal) or the failure text. */
internal data class PlanResult(val sql: String, val exitCode: Int, val error: String)

/**
 * One throw-away PostgreSQL 17 container with any number of databases, plus the `pg-schema-diff` that compares them.
 * Everything is removed on [close]; nothing outlives the Gradle task.
 */
internal class PostgresLab(image: String, private val tool: PgSchemaDiffTool = PgSchemaDiffTool.Docker) : AutoCloseable {
    private val network: Network
    private val postgres: PostgreSQLContainer

    init {
        if (!DockerClientFactory.instance().isDockerAvailable) {
            throw GradleException("sp-core migrations need Docker (PostgreSQL 17 in Testcontainers), but the Docker daemon is not reachable.")
        }
        network = Network.newNetwork()
        postgres = PostgreSQLContainer(DockerImageName.parse(image).asCompatibleSubstituteFor("postgres"))
            .withNetwork(network).withNetworkAliases(ALIAS).withUsername(USER).withPassword(PASSWORD).withDatabaseName("postgres")
        postgres.start()
    }

    val user: String get() = USER
    val password: String get() = PASSWORD

    /** JDBC URL reachable from the host. */
    fun jdbcUrl(database: String): String = "jdbc:postgresql://${postgres.host}:${postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT)}/$database"

    fun createDatabase(name: String) {
        psql("postgres", listOf("-c", "CREATE DATABASE \"$name\""))
    }

    /** Runs a script with `psql`, so extensions, dollar quoting and multiple statements need no parsing here. */
    fun execute(database: String, sql: String) {
        val script = Files.createTempFile("spcore-script", ".sql")
        try {
            Files.writeString(script, sql)
            val target = "/tmp/${script.fileName}"
            postgres.copyFileToContainer(MountableFile.forHostPath(script), target)
            psql(database, listOf("-f", target))
        } finally {
            Files.deleteIfExists(script)
        }
    }

    /** Rows of a query as tab-separated lines (no header), for the few catalog lookups the pipeline needs. */
    fun query(database: String, sql: String): List<List<String>> =
        psql(database, listOf("-At", "-F", "\t", "-c", sql)).lines().filter { it.isNotEmpty() }.map { it.split('\t') }

    private fun psql(database: String, args: List<String>): String {
        val result = postgres.execInContainer("psql", "-U", USER, "-d", database, "-v", "ON_ERROR_STOP=1", "-q", *args.toTypedArray())
        if (result.exitCode != 0) throw GradleException("psql failed on database $database: ${result.stderr.trim()}")
        return result.stdout
    }

    /** SQL that migrates [from] to [to]; [temp] is the scratch database pg-schema-diff validates the plan in. */
    fun plan(from: String, to: String, temp: String, extraArgs: List<String> = emptyList()): PlanResult {
        val args = listOf("plan", "--include-schema", "public", "--include-schema", "history", "--no-concurrent-index-ops") + extraArgs
        return when (tool) {
            is PgSchemaDiffTool.Binary -> planWithBinary(tool.file, args, from, to, temp)
            PgSchemaDiffTool.Docker -> planInDocker(args, from, to, temp)
        }
    }

    private fun planInDocker(args: List<String>, from: String, to: String, temp: String): PlanResult {
        val full = args + dsnArgs { "postgres://$USER:$PASSWORD@$ALIAS:5432/$it?sslmode=disable" }.invoke(from, to, temp)
        val command = "pg-schema-diff " + full.joinToString(" ") { "'$it'" } + "; echo \"$EXIT_MARKER$?\""
        val image = ImageFromDockerfile(IMAGE_NAME, false).withFileFromPath("Dockerfile", dockerfile())
        GenericContainer<Nothing>(image).use { container ->
            container.withNetwork(network)
            container.withCreateContainerCmdModifier { it.withEntrypoint("sh") }
            container.withCommand("-c", command)
            container.withStartupCheckStrategy(OneShotStartupCheckStrategy().withTimeout(Duration.ofMinutes(10)))
            container.start()
            val stdout = container.getLogs(OutputFrame.OutputType.STDOUT)
            val code = stdout.substringAfterLast(EXIT_MARKER).trim().toInt()
            return PlanResult(stdout.substringBeforeLast(EXIT_MARKER).trim(), code, container.getLogs(OutputFrame.OutputType.STDERR).trim())
        }
    }

    private fun planWithBinary(binary: File, args: List<String>, from: String, to: String, temp: String): PlanResult {
        val host = postgres.host
        val port = postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT)
        val full = args + dsnArgs { "postgres://$USER:$PASSWORD@$host:$port/$it?sslmode=disable" }.invoke(from, to, temp)
        val process = ProcessBuilder(listOf(binary.absolutePath) + full).start()
        val errors = process.errorStream.bufferedReader().readText()
        val out = process.inputStream.bufferedReader().readText()
        return PlanResult(out.trim(), process.waitFor(), errors.trim())
    }

    private fun dsnArgs(dsn: (String) -> String): (String, String, String) -> List<String> = { from, to, temp ->
        listOf("--from-dsn", dsn(from), "--to-dsn", dsn(to), "--temp-db-dsn", dsn(temp))
    }

    override fun close() {
        postgres.stop()
        network.close()
    }

    private companion object {
        const val ALIAS = "pg"
        const val USER = "postgres"
        const val PASSWORD = "postgres"
        const val EXIT_MARKER = "__SPCORE_EXIT__"
        // Tag = pinned pg-schema-diff version (also the default build argument of the Dockerfile).
        const val IMAGE_NAME = "spcore/pg-schema-diff:v1.0.10"

        private val dockerfileOnDisk: File by lazy {
            val text = PostgresLab::class.java.getResourceAsStream("/pg-schema-diff/Dockerfile")!!.use { it.readBytes() }
            Files.createTempDirectory("spcore-pg-schema-diff").resolve("Dockerfile").also { Files.write(it, text) }.toFile()
        }

        fun dockerfile() = dockerfileOnDisk.toPath()
    }
}

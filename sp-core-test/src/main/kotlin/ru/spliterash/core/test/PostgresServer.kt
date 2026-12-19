package ru.spliterash.core.test

import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import java.sql.DriverManager
import java.util.concurrent.atomic.AtomicInteger
import javax.sql.DataSource

/** The one PostgreSQL 17 container of the test JVM; every Spring context gets its own database inside it. */
object PostgresServer {
    private const val DEFAULT_IMAGE = "postgres:17-alpine"

    /** How many times the container was started in this JVM: always 0 or 1. */
    val starts = AtomicInteger()

    val container: PostgreSQLContainer by lazy {
        starts.incrementAndGet()
        val image = System.getProperty("spcore.postgres.image") ?: DEFAULT_IMAGE
        PostgreSQLContainer(DockerImageName.parse(image).asCompatibleSubstituteFor("postgres"))
            .withCommand("postgres", "-c", "max_connections=300")
            .also { it.start() }
    }

    private val databases = AtomicInteger()

    /** Creates an empty database and returns its JDBC URL. */
    fun newDatabase(): String {
        val name = "spcore_test_${databases.incrementAndGet()}"
        execute("postgres", "CREATE DATABASE $name")
        // The extensions of the migrations of an application; a test that builds the schema from entities has no migration to create them.
        execute(name, "CREATE EXTENSION IF NOT EXISTS pg_trgm; CREATE EXTENSION IF NOT EXISTS btree_gist")
        return jdbcUrl(name)
    }

    fun jdbcUrl(database: String): String =
        "jdbc:postgresql://${container.host}:${container.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT)}/$database"

    /** Runs one statement as the container user. */
    fun execute(database: String, sql: String) {
        DriverManager.getConnection(jdbcUrl(database), container.username, container.password).use { c ->
            c.createStatement().use { it.execute(sql) }
        }
    }

    /** Empties every table of `public` and `history` (not Flyway's own), so the next class starts from nothing. */
    fun truncateAll(dataSource: DataSource) {
        dataSource.connection.use { c ->
            val tables = c.createStatement().use { s ->
                s.executeQuery(
                    "SELECT string_agg(format('%I.%I', schemaname, tablename), ',') FROM pg_tables " +
                        "WHERE schemaname IN ('public', 'history') AND tablename <> 'flyway_schema_history'",
                ).use { rs -> if (rs.next()) rs.getString(1) else null }
            }
            if (tables != null) c.createStatement().use { it.execute("TRUNCATE $tables RESTART IDENTITY CASCADE") }
        }
    }
}

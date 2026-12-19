package ru.spliterash.core.json

import org.springframework.test.context.DynamicPropertyRegistry
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName

/** One shared PostgreSQL container for all integration tests of the module; the image comes from the version catalog. */
object PostgresIT {
    val container: PostgreSQLContainer by lazy {
        PostgreSQLContainer(
            DockerImageName.parse(System.getProperty("spcore.postgres.image")).asCompatibleSubstituteFor("postgres"),
        ).also { it.start() }
    }

    fun register(registry: DynamicPropertyRegistry) {
        registry.add("spring.datasource.url", container::getJdbcUrl)
        registry.add("spring.datasource.username", container::getUsername)
        registry.add("spring.datasource.password", container::getPassword)
        registry.add("spring.jpa.hibernate.ddl-auto") { "create-drop" }
    }
}

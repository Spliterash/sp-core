package ru.spliterash.core.test

import org.junit.jupiter.api.extension.AfterAllCallback
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.ExtensionContext
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.context.junit.jupiter.SpringExtension
import javax.sql.DataSource

/**
 * Base class of Spring tests that need PostgreSQL 17: a new database in the shared container for every Spring context
 * (cached contexts keep theirs) and the tables emptied after each class, so classes never see each other's rows.
 */
@ExtendWith(PostgresTest.CleanTables::class)
abstract class PostgresTest {
    class CleanTables : AfterAllCallback {
        override fun afterAll(context: ExtensionContext) {
            val dataSource = runCatching { SpringExtension.getApplicationContext(context).getBean(DataSource::class.java) }.getOrNull() ?: return
            PostgresServer.truncateAll(dataSource)
        }
    }

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun postgres(registry: DynamicPropertyRegistry) = register(registry)

        /** For tests that do not inherit from [PostgresTest]; call it from your own `@DynamicPropertySource`. */
        fun register(registry: DynamicPropertyRegistry) {
            // The registry calls the supplier on every lookup: the database must be created once per context.
            val url = lazy { PostgresServer.newDatabase() }
            registry.add("spring.datasource.url") { url.value }
            registry.add("spring.datasource.username") { PostgresServer.container.username }
            registry.add("spring.datasource.password") { PostgresServer.container.password }
        }
    }
}

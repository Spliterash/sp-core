package ru.spliterash.core.example.data

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import ru.spliterash.core.example.ExampleApplication
import ru.spliterash.core.test.PostgresTest

/** The committed V1 migration must produce a schema that Hibernate validates: Flyway first, then `ddl-auto=validate` (sp-core defaults). */
@SpringBootTest(classes = [ExampleApplication::class, AdminConfig::class])
class MigratedStartupTest : PostgresTest() {
    @Autowired lateinit var jdbc: JdbcTemplate

    @Test
    fun `the application starts on the migrated schema`() {
        assertThat(jdbc.queryForObject("select count(*) from public.flyway_schema_history where success", Int::class.java)).isGreaterThanOrEqualTo(1)
    }
}

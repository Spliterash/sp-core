package ru.spliterash.core.data.migration

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.persistence.autoconfigure.EntityScan
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.jdbc.core.JdbcTemplate
import ru.spliterash.core.data.migration.model.Gadget
import ru.spliterash.core.test.PostgresServer

@SpringBootConfiguration
@EnableAutoConfiguration
@EntityScan(basePackageClasses = [Gadget::class])
class FlywayApp

/** Starts the application on the given database: the defaults of sp-core (Flyway first, then `validate`) are what is under test. */
class FlywayStartupTest {
    private fun start(url: String, location: String): ConfigurableApplicationContext = SpringApplicationBuilder(FlywayApp::class.java).run(
        "--spring.main.web-application-type=none",
        "--spring.datasource.url=$url",
        "--spring.datasource.username=${PostgresServer.container.username}",
        "--spring.datasource.password=${PostgresServer.container.password}",
        "--spring.flyway.locations=classpath:flyway/$location",
        "--db-scheduler.enabled=false",
    )

    @Test
    fun `an empty database is migrated and the model is accepted`() {
        start(PostgresServer.newDatabase(), "ok").use { context ->
            val jdbc = JdbcTemplate(context.getBean(javax.sql.DataSource::class.java))

            assertThat(jdbc.queryForObject("select count(*) from public.flyway_schema_history where version = '1' and success", Int::class.java)).isEqualTo(1)
            assertThat(jdbc.queryForObject("select count(*) from gadget", Int::class.java)).isZero()
        }
    }

    @Test
    fun `a model column missing from the migrations stops the start and names the table and the column`() {
        assertThatThrownBy { start(PostgresServer.newDatabase(), "missing").close() }
            .hasStackTraceContaining("missing column")
            .hasStackTraceContaining("price")
            .hasStackTraceContaining("gadget")
    }

    @Test
    fun `an applied migration that was edited stops the start on its checksum`() {
        val url = PostgresServer.newDatabase()
        start(url, "ok").close()

        assertThatThrownBy { start(url, "changed").close() }.hasStackTraceContaining("checksum mismatch")
    }
}

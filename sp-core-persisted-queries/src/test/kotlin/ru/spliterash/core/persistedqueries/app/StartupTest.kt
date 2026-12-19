package ru.spliterash.core.persistedqueries.app

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.boot.WebApplicationType
import org.springframework.boot.builder.SpringApplicationBuilder
import ru.spliterash.core.persistedqueries.SpCorePersistedQuerySupport
import ru.spliterash.core.test.PostgresServer

class StartupTest {
    private fun args(vararg extra: String) = arrayOf(
        "--spring.datasource.url=" + PostgresServer.newDatabase(),
        "--spring.datasource.username=" + PostgresServer.container.username,
        "--spring.datasource.password=" + PostgresServer.container.password,
        "--spring.jpa.hibernate.ddl-auto=create-drop",
        "--spring.jpa.properties.hibernate.hbm2ddl.create_namespaces=true",
        "--spring.flyway.enabled=false",
        "--db-scheduler.enabled=false",
        *extra,
    )

    @Test
    fun `off by default - no support is installed`() {
        SpringApplicationBuilder(PqApp::class.java).web(WebApplicationType.NONE).run(*args()).use {
            assertThat(it.getBeanNamesForType(SpCorePersistedQuerySupport::class.java)).isEmpty()
        }
    }

    @Test
    fun `a folder that does not exist stops the startup and is named in the message`() {
        assertThatThrownBy {
            SpringApplicationBuilder(PqApp::class.java).web(WebApplicationType.NONE)
                .run(*args("--sp-core.persisted-queries.enabled=true", "--sp-core.persisted-queries.storage=FOLDER", "--sp-core.persisted-queries.folder=/nonexistent/pq")).close()
        }.hasStackTraceContaining("/nonexistent/pq")
    }
}

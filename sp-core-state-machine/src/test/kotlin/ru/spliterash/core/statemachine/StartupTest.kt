package ru.spliterash.core.statemachine

import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.boot.WebApplicationType
import org.springframework.boot.builder.SpringApplicationBuilder
import ru.spliterash.core.statemachinebroken.BrokenApp
import ru.spliterash.core.test.PostgresServer

class StartupTest {
    @Test
    fun `a broken table stops the startup and names the machine and the state`() {
        val url = PostgresServer.newDatabase()
        assertThatThrownBy {
            SpringApplicationBuilder(BrokenApp::class.java).web(WebApplicationType.NONE)
                .run(
                    "--spring.datasource.url=$url",
                    "--spring.datasource.username=" + PostgresServer.container.username,
                    "--spring.datasource.password=" + PostgresServer.container.password,
                    "--spring.jpa.hibernate.ddl-auto=create-drop",
                    "--spring.jpa.properties.hibernate.hbm2ddl.create_namespaces=true",
                    "--spring.sql.init.mode=always",
                    "--spring.sql.init.schema-locations=classpath:META-INF/sp-core/static/after/scheduled_tasks.sql",
                    "--spring.jpa.defer-datasource-initialization=true",
                    "--db-scheduler.enabled=false",
                    "--spring.flyway.enabled=false",
                ).close()
        }.hasStackTraceContaining("BrokenMachine").hasStackTraceContaining("AUTO_CLOSED")
    }
}

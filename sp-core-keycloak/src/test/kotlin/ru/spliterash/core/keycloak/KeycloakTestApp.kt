package ru.spliterash.core.keycloak

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.graphql.data.method.annotation.SubscriptionMapping
import org.springframework.stereotype.Controller
import reactor.core.publisher.Flux
import ru.spliterash.core.security.principal.CurrentPrincipal

/** An application with the web layer, GraphQL and Keycloak, and no database: the sp-core modules that need one are left out. */
@SpringBootApplication(
    excludeName = [
        "ru.spliterash.core.data.config.SpCoreDataAutoConfiguration",
        "ru.spliterash.core.data.config.SpCoreConcurrencyAutoConfiguration",
        "ru.spliterash.core.data.config.SpCoreReadAutoConfiguration",
        "ru.spliterash.core.data.config.SpCoreOutboxAutoConfiguration",
        "ru.spliterash.core.data.config.SpCoreEventsAutoConfiguration",
        "ru.spliterash.core.data.config.SpCoreAuditAutoConfiguration",
        "ru.spliterash.core.graphql.SpCoreApiAutoConfiguration",
        "ru.spliterash.core.test.SpCoreTestAutoConfiguration",
        "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
        "org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration",
        "org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration",
        "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration",
        "org.springframework.boot.data.jpa.autoconfigure.DataJpaRepositoriesAutoConfiguration",
        "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration",
        "org.springframework.boot.sql.autoconfigure.init.SqlInitializationAutoConfiguration",
        "com.github.kagkarlsson.scheduler.boot.autoconfigure.DbSchedulerAutoConfiguration",
    ],
)
class KeycloakTestApp {
    @Controller
    class Who {
        @QueryMapping
        fun whoami(): String = CurrentPrincipal.get().let { "${it.accountId}|${it.roles.sorted().joinToString(",")}" }

        @SubscriptionMapping
        fun identity(): Flux<String> = Flux.just(whoami())
    }
}

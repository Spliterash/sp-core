package ru.spliterash.core.data.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/** Settings of the data layer; every key is described in `META-INF/spring-configuration-metadata.json`. */
@ConfigurationProperties("sp-core")
class SpCoreProperties {
    val audit = Audit()
    val datasource = DatasourceProperties()
    val events = Events()
    val concurrency = Concurrency()

    class Audit {
        /** Entities that must never be audited (names or simple names); marking one with `@Audited` fails the startup. */
        var forbiddenEntities: List<String> = listOf("AccountItem", "Match", "AccountStat")

        /** The most entities one change-group rollback may touch. */
        var rollbackMaxEntities: Int = 1000
    }

    class DatasourceProperties {
        val replica = Replica()
    }

    class Replica {
        /** JDBC URL of the read replica; without it everything goes to the primary. */
        var url: String? = null
        var username: String? = null
        var password: String? = null

        /** How long reads of a user who has just written stay on the primary. */
        var stickyWindow: Duration = Duration.ofSeconds(5)
    }

    class Events {
        /** How committed-change notifications reach subscribers: this instance only, or all instances through Redis. */
        var transport: Transport = Transport.LOCAL

        /** Prefix of the Redis channel, `<prefix>:<spring.application.name>:events`. */
        var channelPrefix: String = "sp-core"

        /** Events a slow subscriber may be behind; beyond it the subscription ends with SUBSCRIPTION_LAGGED. */
        var subscriberBuffer: Int = 1024

        /** The largest Redis message; bigger ones are a programming error. */
        var maxMessageBytes: Int = 64 * 1024
    }

    enum class Transport { LOCAL, REDIS }

    class Concurrency {
        /** How long a pessimistic lock may be waited for. */
        var lockTimeout: Duration = Duration.ofSeconds(5)
    }
}

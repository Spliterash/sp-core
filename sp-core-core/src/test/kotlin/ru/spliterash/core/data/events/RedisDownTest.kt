package ru.spliterash.core.data.events

import io.micrometer.core.instrument.MeterRegistry
import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.data.DataTest
import ru.spliterash.core.data.events.model.Tag
import ru.spliterash.core.test.RedisServer
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

@SpringBootTest(classes = [EventsApp::class], properties = ["sp-core.events.transport=redis", "spring.application.name=down", "db-scheduler.enabled=false"])
class RedisDownTest : DataTest() {
    companion object {
        private val redis by lazy { RedisServer().start() }

        @JvmStatic
        @DynamicPropertySource
        fun redisProperties(registry: DynamicPropertyRegistry) {
            registry.add("spring.data.redis.host") { redis.host }
            registry.add("spring.data.redis.port") { redis.port }
        }
    }

    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var sources: SubscriptionSources
    @Autowired lateinit var bus: LocalEventBus
    @Autowired lateinit var meters: MeterRegistry
    @Autowired lateinit var jdbc: JdbcTemplate

    @Test
    fun `with Redis stopped the commit succeeds, the local subscriber is told and the failure is counted`() {
        sources.register("Tag")
        val received = CopyOnWriteArrayList<ChangeNotification>()
        bus.subscribe("entity.Tag").subscribe { received += it }
        await().atMost(Duration.ofSeconds(15)).until { redis.subscribers("sp-core:down:events") == 1 }

        redis.stop()
        val tag = Tag().also { it.name = "no redis" }
        tx.executeWithoutResult { em.persist(tag) }

        assertThat(jdbc.queryForObject("select name from tag where id = ?", String::class.java, tag.id)).isEqualTo("no redis")
        assertThat(received.map { it.entityId }).containsExactly(tag.id)
        await().atMost(Duration.ofSeconds(30)).untilAsserted {
            assertThat(meters.counter("sp_core_events_publish_failures").count()).isGreaterThanOrEqualTo(1.0)
        }
    }
}

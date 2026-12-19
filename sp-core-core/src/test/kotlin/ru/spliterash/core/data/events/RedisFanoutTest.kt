package ru.spliterash.core.data.events

import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.data.DataTest
import ru.spliterash.core.data.events.model.Tag
import ru.spliterash.core.test.RedisServer
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

/** Instance A is the test context, instance B a second context of the same application on the same database and Redis. */
@SpringBootTest(classes = [EventsApp::class], properties = ["sp-core.events.transport=redis", "spring.application.name=fanout", "db-scheduler.enabled=false"])
class RedisFanoutTest : DataTest() {
    companion object {
        private val redis by lazy { RedisServer().start() }

        @JvmStatic
        @DynamicPropertySource
        fun redisProperties(registry: DynamicPropertyRegistry) {
            registry.add("spring.data.redis.host") { redis.host }
            registry.add("spring.data.redis.port") { redis.port }
        }

        const val CHANNEL = "sp-core:fanout:events"
    }

    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var sourcesA: SubscriptionSources
    @Autowired lateinit var busA: LocalEventBus
    @Autowired lateinit var redisTemplate: StringRedisTemplate
    @Autowired lateinit var contextA: ConfigurableApplicationContext
    @Autowired lateinit var jdbc: JdbcTemplate

    private lateinit var contextB: ConfigurableApplicationContext
    private val onA = CopyOnWriteArrayList<ChangeNotification>()
    private val onB = CopyOnWriteArrayList<ChangeNotification>()

    @BeforeEach
    fun startSecondInstance() {
        jdbc.execute("truncate tag")
        val env = contextA.environment
        contextB = SpringApplicationBuilder(EventsApp::class.java).run(
            "--spring.main.web-application-type=none",
            "--spring.application.name=fanout",
            "--spring.datasource.url=${env.getProperty("spring.datasource.url")}",
            "--spring.datasource.username=${env.getProperty("spring.datasource.username")}",
            "--spring.datasource.password=${env.getProperty("spring.datasource.password")}",
            "--spring.jpa.hibernate.ddl-auto=none",
            "--spring.flyway.enabled=false",
            "--db-scheduler.enabled=false",
            "--sp-core.events.transport=redis",
            "--spring.data.redis.host=${redis.host}",
            "--spring.data.redis.port=${redis.port}",
        )
        sourcesA.register("Tag")
        contextB.getBean(SubscriptionSources::class.java).register("Tag")
        busA.subscribe("entity.Tag").subscribe { onA += it }
        contextB.getBean(LocalEventBus::class.java).subscribe("entity.Tag").subscribe { onB += it }
        await().atMost(Duration.ofSeconds(15)).until { redis.subscribers(CHANNEL) == 2 }
    }

    @AfterEach
    fun stopSecondInstance() = contextB.close()

    private fun commitTag(name: String) = Tag().also { it.name = name }.also { tag -> tx.executeWithoutResult { em.persist(tag) } }

    @Test
    fun `a commit on A reaches the subscriber on B and the subscriber on A exactly once`() {
        val tag = commitTag("fanout")

        await().atMost(Duration.ofSeconds(10)).until { onB.isNotEmpty() }
        Thread.sleep(500)

        assertThat(onB.map { it.entityId }).containsExactly(tag.id)
        assertThat(onA.map { it.entityId }).containsExactly(tag.id)
        assertThat(onB.single().kind).isEqualTo(ChangeKind.CREATED)
    }

    @Test
    fun `messages of an unknown format version or unreadable messages are skipped and the next one is delivered`() {
        val ghost = "00000000-0000-7000-8000-000000000099"
        redisTemplate.convertAndSend(
            CHANNEL,
            """{"v":99,"origin":"other","eventId":"e","topic":"entity.Tag","kind":"CREATED","entityType":"Tag","entityId":"$ghost","version":0,"occurredAt":"2026-01-01T00:00:00Z"}""",
        )
        redisTemplate.convertAndSend(CHANNEL, "this is not json")
        redisTemplate.convertAndSend(CHANNEL, """{"v":1,"origin":"other","eventId":"e","topic":"entity.Tag","kind":"NOT_A_KIND","occurredAt":"2026-01-01T00:00:00Z"}""")

        val tag = commitTag("after the bad ones")

        await().atMost(Duration.ofSeconds(10)).until { onB.isNotEmpty() }
        Thread.sleep(300)
        assertThat(onB.map { it.entityId }).containsExactly(tag.id)
    }
}

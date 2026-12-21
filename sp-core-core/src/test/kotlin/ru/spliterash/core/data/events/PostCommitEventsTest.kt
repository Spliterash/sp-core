package ru.spliterash.core.data.events

import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import reactor.core.Disposable
import reactor.core.publisher.BaseSubscriber
import ru.spliterash.core.data.DataTest
import ru.spliterash.core.data.concurrency.Counters
import ru.spliterash.core.data.concurrency.Upserts
import ru.spliterash.core.data.events.model.Hit
import ru.spliterash.core.data.events.model.Tag
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

@SpringBootTest(classes = [EventsApp::class], properties = ["db-scheduler.enabled=false"])
class PostCommitEventsTest : DataTest() {
    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var bus: LocalEventBus
    @Autowired lateinit var sources: SubscriptionSources
    @Autowired lateinit var notifier: ChangeNotifier
    @Autowired lateinit var postCommit: PostCommit
    @Autowired lateinit var counters: Counters
    @Autowired lateinit var upserts: Upserts
    @Autowired lateinit var jdbc: JdbcTemplate

    private val received = CopyOnWriteArrayList<ChangeNotification>()
    private val subscriptions = mutableListOf<Disposable>()

    @BeforeEach
    fun subscribe() {
        jdbc.execute("truncate tag, hit")
        sources.register("Tag", "Hit")
        subscriptions += bus.subscribe("entity.Tag").subscribe { received += it }
        subscriptions += bus.subscribe("entity.Hit").subscribe { received += it }
        subscriptions += bus.subscribe("tag.renamed").subscribe { received += it }
    }

    @AfterEach
    fun unsubscribe() = subscriptions.forEach(Disposable::dispose)

    /** Delivery is on another thread: waits for [count] events and then for silence. */
    private fun delivered(count: Int): List<ChangeNotification> {
        await().atMost(Duration.ofSeconds(5)).pollInterval(Duration.ofMillis(10)).until { received.size >= count }
        Thread.sleep(100)
        return received
    }

    private fun persistTag(name: String) = Tag().also { it.name = name }.also { tag -> tx.executeWithoutResult { em.persist(tag) } }

    @Test
    fun `a rolled back change publishes nothing`() {
        assertThatThrownBy {
            tx.executeWithoutResult {
                em.persist(Tag().also { it.name = "rolled back" })
                em.flush()
                error("rollback")
            }
        }.hasMessage("rollback")

        assertThat(delivered(0)).isEmpty()
    }

    @Test
    fun `a commit publishes the id and the new version of each change`() {
        val tag = persistTag("a")
        assertThat(delivered(1).map { Triple(it.kind, it.entityId, it.version) }).containsExactly(Triple(ChangeKind.CREATED, tag.id, 0L))

        tx.executeWithoutResult { em.find(Tag::class.java, tag.id).name = "b" }
        tx.executeWithoutResult { em.remove(em.find(Tag::class.java, tag.id)) }

        assertThat(delivered(3).map { it.kind to it.version }).containsExactly(ChangeKind.CREATED to 0L, ChangeKind.UPDATED to 1L, ChangeKind.DELETED to 1L)
        assertThat(received).allSatisfy {
            assertThat(it.topic).isEqualTo("entity.Tag")
            assertThat(it.entityType).isEqualTo("Tag")
            assertThat(it.entityId).isEqualTo(tag.id)
        }
    }

    @Test
    fun `an entity type nobody subscribes to is not published`() {
        tx.executeWithoutResult { em.persist(ru.spliterash.core.data.events.model.Note().also { it.text = "quiet" }) }
        assertThat(delivered(0)).isEmpty()
    }

    @Test
    fun `a domain event goes out after the commit and never on a rollback`() {
        assertThatThrownBy {
            tx.executeWithoutResult { postCommit.publish("tag.renamed", mapOf("name" to "lost")); error("rollback") }
        }.hasMessage("rollback")
        assertThat(received).isEmpty()

        tx.executeWithoutResult {
            postCommit.publish("tag.renamed", mapOf("name" to "kept"))
            assertThat(received).describedAs("not before the commit").isEmpty()
        }

        val event = delivered(1).single()
        assertThat(event.kind).isEqualTo(ChangeKind.DOMAIN)
        assertThat(event.data!!.get("name").asString()).isEqualTo("kept")
    }

    @Test
    fun `a domain event outside a transaction is an error`() {
        assertThatThrownBy { postCommit.publish("tag.renamed", mapOf("a" to 1)) }.isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun `counters and upserts tell the subscribers themselves`() {
        val hit = Hit().also { it.slot = "s" }
        assertThat(tx.execute { upserts.insertIfAbsent(hit, "slot") }).isTrue()
        tx.executeWithoutResult { counters.increment(Hit::class.java, hit.id, Hit::count, 1) }

        assertThat(delivered(2).map { it.kind to it.entityId }).containsExactly(ChangeKind.CREATED to hit.id, ChangeKind.UPDATED to hit.id)
        assertThat(received.first().version).isZero()
    }

    @Test
    fun `a subscriber that does not read does not stop the other one from getting 10000 events`() {
        val stuck = object : BaseSubscriber<ChangeNotification>() {
            override fun hookOnSubscribe(subscription: org.reactivestreams.Subscription) = Unit // never requests anything
        }
        bus.subscribe("load").subscribe(stuck)
        val delivered = AtomicInteger()
        subscriptions += bus.subscribe("load").subscribe { delivered.incrementAndGet() }

        repeat(10_000) { notifier.publish(ChangeNotification("load", ChangeKind.DOMAIN, occurredAt = Instant.EPOCH, entityId = UUID.randomUUID())) }

        await().atMost(Duration.ofSeconds(10)).until { delivered.get() == 10_000 }
        stuck.dispose()
    }
}

package ru.spliterash.core.data.concurrency

import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.data.DataTest
import ru.spliterash.core.data.concurrency.model.AuditedCounter
import ru.spliterash.core.data.concurrency.model.Gate
import ru.spliterash.core.test.MutableClock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The same checks in both modes of `hibernate.criteria.copy_tree`: the known problem is that `onConflict` may be lost in a copied tree. */
abstract class UpsertContract : DataTest() {
    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var upserts: Upserts
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var clock: MutableClock

    private fun gate(slot: String, payload: String = "p") = Gate().also { it.slot = slot; it.payload = payload }

    @Test
    fun `a new row gets UUIDv7, version 0 and clock times`() {
        clock.set(Instant.parse("2026-02-01T00:00:00Z"))
        val gate = gate("fresh-$name")
        assertThat(tx.execute { upserts.insertIfAbsent(gate, "slot") }).isTrue()
        assertThat(gate.id.version()).isEqualTo(7)
        assertThat(jdbc.queryForObject("select version from gate where slot = ?", Int::class.java, "fresh-$name")).isEqualTo(0)
        assertThat(jdbc.queryForObject("select created_at from gate where slot = ?", java.sql.Timestamp::class.java, "fresh-$name")!!.toInstant())
            .isEqualTo(Instant.parse("2026-02-01T00:00:00Z"))
    }

    @Test
    fun `two parallel transactions on the same key leave one row, one inserted and one already there`() {
        val key = "gate-$name"
        val firstInserted = CountDownLatch(1)
        val secondStarted = CountDownLatch(1)
        val results = inParallel(
            {
                tx.execute {
                    val inserted = upserts.insertIfAbsent(gate(key), "slot")
                    firstInserted.countDown()
                    secondStarted.await(5, TimeUnit.SECONDS)
                    Thread.sleep(300) // the second insert is now waiting for this transaction
                    inserted
                }
            },
            {
                firstInserted.await(5, TimeUnit.SECONDS)
                secondStarted.countDown()
                tx.execute { upserts.insertIfAbsent(gate(key), "slot") }
            },
        ).map { it.get() }

        assertThat(results).containsExactlyInAnyOrder(true, false)
        assertThat(jdbc.queryForObject("select count(*) from gate where slot = ?", Int::class.java, key)).isEqualTo(1)
    }

    @Test
    fun `update mode bumps the version and keeps createdAt`() {
        val key = "update-$name"
        clock.set(Instant.parse("2026-03-01T00:00:00Z"))
        tx.executeWithoutResult { upserts.upsert(gate(key, "v0"), listOf("slot"), listOf("payload")) }
        clock.advance(Duration.ofHours(1))
        tx.executeWithoutResult { upserts.upsert(gate(key, "v1"), listOf("slot"), listOf("payload")) }
        tx.executeWithoutResult { upserts.upsert(gate(key, "v2"), listOf("slot"), listOf("payload")) }
        assertThat(jdbc.queryForObject("select version from gate where slot = ?", Int::class.java, key)).isEqualTo(2)
        clock.advance(Duration.ofHours(1))
        tx.executeWithoutResult { upserts.upsert(gate(key, "v3"), listOf("slot"), listOf("payload")) }

        val row = jdbc.queryForMap("select version, payload, created_at, updated_at from gate where slot = ?", key)
        assertThat(row["version"]).isEqualTo(3)
        assertThat(row["payload"]).isEqualTo("v3")
        assertThat((row["created_at"] as java.sql.Timestamp).toInstant()).isEqualTo(Instant.parse("2026-03-01T00:00:00Z"))
        assertThat((row["updated_at"] as java.sql.Timestamp).toInstant()).isEqualTo(Instant.parse("2026-03-01T02:00:00Z"))
    }

    @Test
    fun `an association is stored through its id and null columns stay null`() {
        val owner = ru.spliterash.core.data.concurrency.model.Account().also { it.name = "owner-$name" }
        tx.executeWithoutResult { em.persist(owner) }
        val gate = gate("owned-$name").also { it.owner = owner }
        assertThat(tx.execute { upserts.insertIfAbsent(gate, "slot") }).isTrue()
        assertThat(jdbc.queryForObject("select owner_id from gate where slot = ?", java.util.UUID::class.java, "owned-$name")).isEqualTo(owner.id)
        tx.executeWithoutResult { upserts.insertIfAbsent(gate("bare-$name"), "slot") }
        assertThat(jdbc.queryForObject("select owner_id from gate where slot = ?", java.util.UUID::class.java, "bare-$name")).isNull()
    }

    @Test
    fun `insertOrAdd adds to existing rows, creates the missing ones and stores JSON`() {
        fun row(slot: String, hits: Int) = gate("$slot-$name").also { it.hits = hits; it.tags = mapOf("map" to "dust") }
        tx.executeWithoutResult { upserts.insertOrAdd(listOf(row("a", 2), row("b", 3)), listOf("slot"), Gate::hits) }
        tx.executeWithoutResult { upserts.insertOrAdd(listOf(row("a", 5), row("c", 1)), listOf("slot"), Gate::hits) }
        val hits = { slot: String -> jdbc.queryForObject("select hits from gate where slot = ?", Int::class.java, "$slot-$name") }
        assertThat(listOf(hits("a"), hits("b"), hits("c"))).containsExactly(7, 3, 1)
        assertThat(jdbc.queryForObject("select tags ->> 'map' from gate where slot = ?", String::class.java, "a-$name")).isEqualTo("dust")
    }

    @Test
    fun `an audited entity is refused`() {
        assertThatThrownBy { tx.executeWithoutResult { upserts.insertIfAbsent(AuditedCounter(), "id") } }
            .isInstanceOf(IllegalArgumentException::class.java).hasMessageContaining("audited")
    }

    private val name: String get() = javaClass.simpleName
}

@SpringBootTest(classes = [ConcurrencyApp::class])
@TestPropertySource(properties = ["spring.jpa.properties.hibernate.criteria.copy_tree=true"])
class UpsertCopyTreeEnabledTest : UpsertContract()

@SpringBootTest(classes = [ConcurrencyApp::class])
@TestPropertySource(properties = ["spring.jpa.properties.hibernate.criteria.copy_tree=false"])
class UpsertCopyTreeDisabledTest : UpsertContract()

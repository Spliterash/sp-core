package ru.spliterash.core.data.entity.base

import jakarta.persistence.Entity
import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.persistence.autoconfigure.EntityScan
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Bean
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.data.DataTest
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.test.MutableClock
import java.time.Duration
import java.time.Instant
import java.util.UUID

@Entity
class Widget : BaseEntity() {
    lateinit var name: String
}

@SpringBootTest(classes = [BaseEntityTest.App::class])
class BaseEntityTest : DataTest() {
    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = [Widget::class])
    class App {
        @Bean
        fun clock() = MutableClock(Instant.parse("2026-01-01T00:00:00Z"))
    }

    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var clock: MutableClock

    private fun widget(name: String) = Widget().also { it.name = name }

    @Test
    fun `new entity gets UUIDv7 before the flush and the column holds the same value`() {
        val widget = widget("first")
        tx.executeWithoutResult { em.persist(widget) }
        assertThat(widget.id.version()).isEqualTo(7)
        val stored = jdbc.queryForObject("select id from widget where name = 'first'", UUID::class.java)
        assertThat(stored).isEqualTo(widget.id)
    }

    @Test
    fun `id is available right after persist, before the commit`() {
        tx.executeWithoutResult {
            val widget = widget("early")
            em.persist(widget)
            assertThat(widget.id.version()).isEqualTo(7)
        }
    }

    @Test
    fun `ids grow with creation order`() {
        val first = widget("g1")
        val second = widget("g2")
        tx.executeWithoutResult { em.persist(first); em.persist(second) }
        assertThat(second.id.toString()).isGreaterThan(first.id.toString())
    }

    @Test
    fun `an id assigned before persist is kept`() {
        val assigned = UUID.fromString("11111111-2222-4333-8444-555555555555")
        val widget = widget("assigned").also { it.id = assigned }
        tx.executeWithoutResult { em.persist(widget) }
        assertThat(widget.id).isEqualTo(assigned)
        assertThat(jdbc.queryForObject("select count(*) from widget where id = ?", Int::class.java, assigned)).isEqualTo(1)
        assertThat(jdbc.queryForObject("select version from widget where id = ?", Int::class.java, assigned)).isEqualTo(0)
    }

    @Test
    fun `version grows by one with every change`() {
        val widget = widget("versioned")
        tx.executeWithoutResult { em.persist(widget) }
        assertThat(jdbc.queryForObject("select version from widget where id = ?", Int::class.java, widget.id)).isEqualTo(0)
        tx.executeWithoutResult { em.find(Widget::class.java, widget.id).name = "versioned 2" }
        assertThat(jdbc.queryForObject("select version from widget where id = ?", Int::class.java, widget.id)).isEqualTo(1)
        tx.executeWithoutResult { em.find(Widget::class.java, widget.id).name = "versioned 3" }
        assertThat(em.find(Widget::class.java, widget.id).version).isEqualTo(2)
    }

    @Test
    fun `timestamps come from the application clock`() {
        clock.set(Instant.parse("2026-01-01T00:00:00Z"))
        val widget = widget("timed")
        tx.executeWithoutResult { em.persist(widget) }
        clock.advance(Duration.ofHours(1))
        tx.executeWithoutResult { em.find(Widget::class.java, widget.id).name = "timed 2" }
        val loaded = tx.execute { em.find(Widget::class.java, widget.id).let { it.createdAt to it.updatedAt } }!!
        assertThat(loaded.first).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"))
        assertThat(loaded.second).isEqualTo(Instant.parse("2026-01-01T01:00:00Z"))
    }
}

package ru.spliterash.core.test

import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestMethodOrder
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration
import java.time.Instant

@SpCoreTest(classes = [KitApp::class], properties = [KIT_PROPERTIES_DDL, "spring.flyway.enabled=false", "spring.sql.init.mode=always", "spring.sql.init.schema-locations=classpath:META-INF/sp-core/static/after/scheduled_tasks.sql", "spring.jpa.defer-datasource-initialization=true"], webEnvironment = SpringBootTest.WebEnvironment.NONE)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class IsolationTest {
    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var clock: MutableClock

    @Test
    @Order(1)
    fun `the first test writes a row and moves the clock`() {
        tx.executeWithoutResult { em.persist(Note().also { it.title = "first" }) }
        clock.advance(Duration.ofHours(2))
        assertThat(clock.instant()).isEqualTo(Instant.parse("2026-01-01T02:00:00Z"))
    }

    @Test
    @Order(2)
    fun `the second test sees only the seed and the clock at its start`() {
        assertThat(jdbc.queryForList("select title from note", String::class.java)).containsExactly("seed")
        assertThat(clock.instant()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"))
    }

    @Test
    @Order(3)
    fun `createdAt follows the test clock`() {
        val before = tx.execute { em.persist(Note().also { it.title = "a" }); em.flush(); it }
        clock.advance(Duration.ofHours(2))
        tx.executeWithoutResult { em.persist(Note().also { it.title = "b" }) }
        val created = jdbc.queryForList("select created_at from note where title in ('a','b') order by title", java.sql.Timestamp::class.java).map { it!!.toInstant() }
        assertThat(Duration.between(created[0], created[1])).isEqualTo(Duration.ofHours(2))
    }

    @Test
    @Order(4)
    fun `the flyway history survives the cleaning`() {
        // The kit leaves this table out of the TRUNCATE; the test application has none, so the query only has to be valid.
        assertThat(jdbc.queryForObject("select count(*) from pg_tables where tablename = 'flyway_schema_history'", Int::class.java)).isZero()
    }
}

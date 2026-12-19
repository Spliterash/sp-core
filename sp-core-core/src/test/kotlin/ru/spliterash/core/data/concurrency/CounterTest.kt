package ru.spliterash.core.data.concurrency

import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.data.DataTest
import ru.spliterash.core.data.concurrency.model.Account
import ru.spliterash.core.data.concurrency.model.AuditedCounter

@SpringBootTest(classes = [ConcurrencyApp::class])
class CounterTest : DataTest() {
    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var counters: Counters
    @Autowired lateinit var jdbc: JdbcTemplate

    @Test
    fun `fifty parallel increments add exactly fifty and never touch the version`() {
        val account = Account().also { it.name = "hot"; it.balance = 100 }
        tx.executeWithoutResult { em.persist(account) }

        val results = inParallel(*Array(50) { { tx.executeWithoutResult { counters.increment(Account::class.java, account.id, Account::balance, 1) } } })

        results.forEach { it.get() }
        assertThat(jdbc.queryForObject("select balance from account where id = ?", Int::class.java, account.id)).isEqualTo(150)
        assertThat(jdbc.queryForObject("select version from account where id = ?", Int::class.java, account.id)).isEqualTo(0)
    }

    @Test
    fun `a copy loaded in the transaction is refreshed`() {
        val account = Account().also { it.name = "loaded"; it.balance = 1 }
        tx.executeWithoutResult { em.persist(account) }
        val seen = tx.execute {
            val loaded = em.find(Account::class.java, account.id)
            counters.increment(Account::class.java, account.id, Account::balance, 5)
            loaded.balance
        }
        assertThat(seen).isEqualTo(6)
    }

    @Test
    fun `a missing record is reported, not an error`() {
        assertThat(tx.execute { counters.increment(Account::class.java, java.util.UUID.randomUUID(), Account::balance, 1) }).isFalse()
    }

    @Test
    fun `an audited entity is refused and nothing changes`() {
        val counter = AuditedCounter()
        tx.executeWithoutResult { em.persist(counter) }
        assertThatThrownBy { tx.executeWithoutResult { counters.increment(AuditedCounter::class.java, counter.id, AuditedCounter::hits, 1) } }
            .isInstanceOf(IllegalArgumentException::class.java).hasMessageContaining("audited")
        assertThat(jdbc.queryForObject("select hits from audited_counter where id = ?", Int::class.java, counter.id)).isEqualTo(0)
    }
}

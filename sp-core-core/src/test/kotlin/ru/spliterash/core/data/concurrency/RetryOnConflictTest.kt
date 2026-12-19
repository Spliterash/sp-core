package ru.spliterash.core.data.concurrency

import jakarta.persistence.EntityManager
import jakarta.persistence.OptimisticLockException
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.IllegalTransactionStateException
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.data.DataTest
import ru.spliterash.core.data.concurrency.model.Account
import java.sql.SQLException

@SpringBootTest(classes = [ConcurrencyApp::class])
class RetryOnConflictTest : DataTest() {
    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var retry: ConflictRetry
    @Autowired lateinit var jdbc: JdbcTemplate

    private fun count(name: String) = jdbc.queryForObject("select count(*) from account where name = ?", Int::class.java, name)!!

    @Test
    fun `the second attempt succeeds and the first one is rolled back`() {
        var attempts = 0
        retry.retryOnConflict(attempts = 3) {
            attempts++
            em.persist(Account().also { it.name = "retry-$attempts" })
            em.flush()
            if (attempts == 1) throw OptimisticLockException("conflict")
        }
        assertThat(attempts).isEqualTo(2)
        assertThat(count("retry-1")).isEqualTo(0)
        assertThat(count("retry-2")).isEqualTo(1)
    }

    @Test
    fun `deadlock, serialization failure and lock timeout are retried`() {
        listOf("40001", "40P01", "55P03").forEach { state ->
            var attempts = 0
            retry.retryOnConflict(attempts = 2) {
                attempts++
                if (attempts == 1) throw RuntimeException("wrapped", SQLException("boom", state))
            }
            assertThat(attempts).describedAs(state).isEqualTo(2)
        }
    }

    @Test
    fun `when all attempts fail the last exception is thrown`() {
        var attempts = 0
        assertThatThrownBy {
            retry.retryOnConflict(attempts = 3) { attempts++; throw OptimisticLockException("conflict #$attempts") }
        }.isInstanceOf(OptimisticLockException::class.java).hasMessage("conflict #3")
        assertThat(attempts).isEqualTo(3)
    }

    @Test
    fun `other failures are not retried`() {
        var attempts = 0
        assertThatThrownBy { retry.retryOnConflict(attempts = 3) { attempts++; error("business rule") } }.hasMessage("business rule")
        assertThat(attempts).isEqualTo(1)
    }

    @Test
    fun `calling it inside a transaction is rejected without running the work`() {
        var ran = false
        tx.executeWithoutResult {
            assertThatThrownBy { retry.retryOnConflict { ran = true } }.isInstanceOf(IllegalTransactionStateException::class.java)
        }
        assertThat(ran).isFalse()
    }
}

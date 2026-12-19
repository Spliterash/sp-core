package ru.spliterash.core.data.concurrency

import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.IllegalTransactionStateException
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.data.DataTest
import ru.spliterash.core.data.concurrency.model.Account
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.UUID

@SpringBootTest(classes = [ConcurrencyApp::class])
@TestPropertySource(properties = ["sp-core.concurrency.lock-timeout=800ms"])
class LockForUpdateTest : DataTest() {
    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var locks: RowLocks

    private fun account(name: String): UUID = Account().also { it.name = name; tx.executeWithoutResult { _ -> em.persist(it) } }.id

    /** Holds the lock for [holdMillis] in a background transaction and returns once the lock is taken. */
    private fun holder(id: UUID, holdMillis: Long, newName: String): Thread {
        val locked = CountDownLatch(1)
        val thread = Thread {
            tx.executeWithoutResult {
                locks.lockForUpdate(Account::class.java, id)!!.name = newName
                locked.countDown()
                Thread.sleep(holdMillis)
            }
        }
        thread.start()
        check(locked.await(10, TimeUnit.SECONDS))
        return thread
    }

    @Test
    fun `the second transaction waits for the first and sees its result`() {
        val id = account("before")
        val first = holder(id, 300, "after the first")
        val seen = tx.execute { locks.lockForUpdate(Account::class.java, id)!!.name }
        first.join()
        assertThat(seen).isEqualTo("after the first")
    }

    @Test
    fun `waiting longer than the timeout is a retryable lock timeout`() {
        val id = account("timeout")
        val first = holder(id, 2500, "slow")
        val failure = runCatching { tx.execute { locks.lockForUpdate(Account::class.java, id) } }.exceptionOrNull()
        first.join()
        assertThat(failure).isNotNull()
        assertThat(generateSequence(failure) { it.cause }.filterIsInstance<java.sql.SQLException>().map { it.sqlState }.toList()).contains("55P03")
        assertThat(Conflicts.isRetryable(failure!!)).isTrue()
    }

    @Test
    fun `outside a transaction the lock is refused`() {
        runCatching { locks.lockForUpdate(Account::class.java, UUID.randomUUID()) }
            .let { assertThat(it.exceptionOrNull()).isInstanceOf(IllegalTransactionStateException::class.java) }
    }

    @Test
    fun `a missing record gives null`() {
        assertThat(tx.execute { locks.lockForUpdate(Account::class.java, UUID.randomUUID()) }).isNull()
    }
}

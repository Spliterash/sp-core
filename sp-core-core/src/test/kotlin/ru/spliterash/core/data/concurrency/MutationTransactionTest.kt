package ru.spliterash.core.data.concurrency

import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.IllegalTransactionStateException
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.annotations.VersionConflictException
import ru.spliterash.core.data.DataTest
import ru.spliterash.core.data.concurrency.model.Account
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.UUID

@SpringBootTest(classes = [ConcurrencyApp::class])
class MutationTransactionTest : DataTest() {
    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var mutations: MutationTransaction
    @Autowired lateinit var jdbc: JdbcTemplate

    private fun accountAtVersion(name: String, version: Int): UUID {
        val account = Account().also { it.name = name }
        tx.executeWithoutResult { em.persist(account) }
        repeat(version) { n -> tx.executeWithoutResult { em.find(Account::class.java, account.id).name = "$name-$n" } }
        return account.id
    }

    private fun versionOf(id: UUID) = jdbc.queryForObject("select version from account where id = ?", Int::class.java, id)!!

    @Test
    fun `a stale expected version is a conflict with the current version and changes nothing`() {
        val id = accountAtVersion("stale", 3)
        val name = jdbc.queryForObject("select name from account where id = ?", String::class.java, id)

        assertThatThrownBy {
            mutations.run { em.find(Account::class.java, id).expectVersion(2).name = "mine" }
        }.isInstanceOfSatisfying(VersionConflictException::class.java) {
            assertThat(it.currentVersion).isEqualTo(3)
            assertThat(it.id).isEqualTo(id)
            assertThat(it.type).isEqualTo("Account")
        }
        assertThat(jdbc.queryForObject("select name from account where id = ?", String::class.java, id)).isEqualTo(name)
        assertThat(versionOf(id)).isEqualTo(3)
    }

    @Test
    fun `two parallel mutations of the same version, one wins and the other gets the new version`() {
        val id = accountAtVersion("race", 3)
        val bothLoaded = CountDownLatch(2)
        fun mutation(name: String) = {
            mutations.run {
                val account = em.find(Account::class.java, id).expectVersion(3)
                bothLoaded.countDown()
                bothLoaded.await(10, TimeUnit.SECONDS)
                account.name = name
            }
        }
        val results = inParallel(mutation("A"), mutation("B"))

        val failures = results.mapNotNull { f -> runCatching { f.get() }.exceptionOrNull() }
        assertThat(failures).hasSize(1)
        val conflict = (failures.single() as ExecutionException).cause
        assertThat(conflict).isInstanceOfSatisfying(VersionConflictException::class.java) { assertThat(it.currentVersion).isEqualTo(4) }
        assertThat(versionOf(id)).isEqualTo(4)
    }

    @Test
    fun `the entry refuses to run inside a transaction`() {
        tx.executeWithoutResult {
            assertThatThrownBy { mutations.run { 1 } }.isInstanceOf(IllegalTransactionStateException::class.java)
        }
    }

    @Test
    fun `the result of the block is returned and committed`() {
        val created = mutations.run { Account().also { it.name = "kept"; em.persist(it) }.id }
        assertThat(jdbc.queryForObject("select name from account where id = ?", String::class.java, created)).isEqualTo("kept")
    }
}

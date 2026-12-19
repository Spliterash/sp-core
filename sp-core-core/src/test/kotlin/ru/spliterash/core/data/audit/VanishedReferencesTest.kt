package ru.spliterash.core.data.audit

import jakarta.persistence.EntityManager
import jakarta.persistence.EntityManagerFactory
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.transaction.PlatformTransactionManager
import ru.spliterash.core.data.DataTest
import ru.spliterash.core.data.concurrency.ConstraintViolationResolver
import ru.spliterash.core.data.concurrency.MutationTransaction
import ru.spliterash.core.data.concurrency.ReferencesVanishedException
import ru.spliterash.core.data.read.ReadTransactions

@SpringBootTest(classes = [AuditApp::class], properties = ["db-scheduler.enabled=false"])
class VanishedReferencesTest : DataTest() {
    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var emf: EntityManagerFactory
    @Autowired lateinit var transactions: PlatformTransactionManager
    @Autowired lateinit var reads: ReadTransactions

    private fun mutations(resolver: ConstraintViolationResolver) = MutationTransaction(transactions, reads, em, emf, listOf(resolver))

    @Test
    fun `when the blocking references vanished the operation is repeated once`() {
        var attempts = 0
        val vanished = ConstraintViolationResolver { ReferencesVanishedException(it) }

        val result = mutations(vanished).run { if (++attempts == 1) error("blocked by a reference") else "done" }

        assertThat(result).isEqualTo("done")
        assertThat(attempts).isEqualTo(2)
    }

    @Test
    fun `when it vanishes again the original error is thrown, not a third attempt`() {
        var attempts = 0
        val vanished = ConstraintViolationResolver { ReferencesVanishedException(it) }

        assertThatThrownBy { mutations(vanished).run { attempts++; error("blocked by a reference") } }.hasMessage("blocked by a reference")

        assertThat(attempts).isEqualTo(2)
    }
}

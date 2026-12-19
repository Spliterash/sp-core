package ru.spliterash.core.example.data

import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.data.audit.AuditContextProvider
import ru.spliterash.core.data.audit.ChangeGroup
import ru.spliterash.core.data.audit.RevisionKind
import ru.spliterash.core.example.ExampleApplication
import ru.spliterash.core.example.Wallet
import ru.spliterash.core.example.WalletStore
import ru.spliterash.core.test.PostgresTest
import java.util.UUID

val ADMIN: UUID = UUID.fromString("00000000-0000-7000-8000-0000000000aa")

@TestConfiguration
class AdminConfig {
    @Bean
    fun admin() = AuditContextProvider { ADMIN }

    // The wallet part of the example has no store implementation; this test is about the catalog.
    @Bean
    fun walletStore() = object : WalletStore {
        override fun find(id: UUID): Wallet? = null
    }
}

@SpringBootTest(classes = [ExampleApplication::class, AdminConfig::class])
@TestPropertySource(
    properties = [
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.hbm2ddl.create_namespaces=true",
        "spring.flyway.enabled=false",
        "spring.sql.init.mode=always", "spring.sql.init.schema-locations=classpath:META-INF/sp-core/static/after/scheduled_tasks.sql",
    ],
)
class AuditExampleTest : PostgresTest() {
    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var change: ChangeDiscount
    @Autowired lateinit var promos: PromoHistory
    @Autowired lateinit var jdbc: JdbcTemplate

    private fun promo(discount: Int) = Promo().also { it.title = "sale"; it.discount = discount }.also { p -> tx.executeWithoutResult { em.persist(p) } }

    private fun discount(id: UUID) = jdbc.queryForObject("select discount from promo where id = ?", Int::class.java, id)!!

    @Test
    fun `an admin changes a promo, reads its history and restores an old version`() {
        val promo = promo(10)
        change.change(promo.id, expectedVersion = 0, discount = 20)
        change.change(promo.id, expectedVersion = 1, discount = 30)

        val history = promos.of(promo.id)
        assertThat(history.map { it.kind }).containsExactly(RevisionKind.UPDATED, RevisionKind.UPDATED, RevisionKind.CREATED)
        assertThat(history.map { it.changedFields }).containsExactly(setOf("discount"), setOf("discount"), emptySet())
        assertThat(history.first().authorId).isEqualTo(ADMIN)

        promos.restore(promo.id, history.last().revision, expectedVersion = 2)

        assertThat(discount(promo.id)).isEqualTo(10)
        assertThat(promos.of(promo.id)).hasSize(4)
    }

    @Test
    fun `a bulk operation is one change group that can be undone`() {
        val first = promo(10)
        val second = promo(10)
        val group = UUID.randomUUID()

        ChangeGroup.run(group) {
            change.change(first.id, 0, 50)
            change.change(second.id, 0, 60)
        }
        assertThat(discount(first.id)).isEqualTo(50)

        promos.undo(group)

        assertThat(discount(first.id)).isEqualTo(10)
        assertThat(discount(second.id)).isEqualTo(10)
    }
}

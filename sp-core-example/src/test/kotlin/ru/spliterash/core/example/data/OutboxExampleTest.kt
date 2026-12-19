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
import ru.spliterash.core.example.ExampleApplication
import ru.spliterash.core.example.Wallet
import ru.spliterash.core.example.WalletStore
import ru.spliterash.core.test.ScheduledTasks
import ru.spliterash.core.test.PostgresTest
import java.util.UUID

@TestConfiguration
class WalletStoreConfig {
    // The wallet part of the example has no store implementation; this test is about the catalog.
    @Bean
    fun walletStore() = object : WalletStore {
        override fun find(id: UUID): Wallet? = null
    }
}

@SpringBootTest(
    classes = [ExampleApplication::class, WalletStoreConfig::class],
    properties = ["sp-core.test.outbox-manual=true"],
)
@TestPropertySource(
    properties = [
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.hbm2ddl.create_namespaces=true",
        "spring.flyway.enabled=false",
        "spring.sql.init.mode=always", "spring.sql.init.schema-locations=classpath:META-INF/sp-core/static/after/scheduled_tasks.sql",
    ],
)
class OutboxExampleTest : PostgresTest() {
    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var buy: BuyProduct
    @Autowired lateinit var receipt: SendReceiptTask
    @Autowired lateinit var drain: ScheduledTasks
    @Autowired lateinit var jdbc: JdbcTemplate

    private fun productWithStock(stock: Int) = Product().also {
        it.title = "p"
        it.stock = stock
        it.category = Category().also { c -> c.name = "c"; tx.executeWithoutResult { _ -> em.persist(c) } }
        tx.executeWithoutResult { _ -> em.persist(it) }
    }

    @Test
    fun `the purchase and its receipt are committed together and the receipt is sent by the drain`() {
        val product = productWithStock(5)
        val order = UUID.randomUUID()

        assertThat(tx.execute { buy(order, product.id, 2) }).isTrue()

        assertThat(jdbc.queryForObject("select stock from product where id = ?", Int::class.java, product.id)).isEqualTo(3)
        assertThat(receipt.sent).isEmpty()
        drain.runDue()
        assertThat(receipt.sent).containsExactly(ReceiptData(product.id, 2))
    }

    @Test
    fun `a failed purchase queues nothing`() {
        val product = productWithStock(1)
        receipt.sent.clear()

        assertThat(tx.execute { buy(UUID.randomUUID(), product.id, 2) }).isFalse()

        drain.runDue()
        assertThat(receipt.sent).isEmpty()
        assertThat(jdbc.queryForObject("select count(*) from scheduled_tasks", Int::class.java)).isZero()
    }
}

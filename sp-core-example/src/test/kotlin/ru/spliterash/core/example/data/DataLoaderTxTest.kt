package ru.spliterash.core.example.data

import com.zaxxer.hikari.HikariDataSource
import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.TransactionExecution
import org.springframework.transaction.TransactionExecutionListener
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.example.ExampleApplication
import ru.spliterash.core.example.Wallet
import ru.spliterash.core.example.WalletStore
import ru.spliterash.core.test.PostgresTest
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import javax.sql.DataSource

class TransactionLog : TransactionExecutionListener {
    val readOnlyFlags = CopyOnWriteArrayList<Boolean>()

    override fun afterBegin(transaction: TransactionExecution, beginFailure: Throwable?) {
        readOnlyFlags += transaction.isReadOnly
    }
}

@TestConfiguration
class TransactionLogConfig {
    @Bean
    fun transactionLog() = TransactionLog()

    // The wallet part of the example has no store implementation; this test is about the catalog.
    @Bean
    fun walletStore() = object : WalletStore {
        override fun find(id: UUID): Wallet? = null
    }
}

@SpringBootTest(classes = [ExampleApplication::class, TransactionLogConfig::class])
@TestPropertySource(
    properties = [
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.hbm2ddl.create_namespaces=true",
        "spring.flyway.enabled=false",
        "spring.sql.init.mode=always", "spring.sql.init.schema-locations=classpath:META-INF/sp-core/static/after/scheduled_tasks.sql",
    ],
)
class DataLoaderTxTest : PostgresTest() {
    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var loader: CategoryProductsLoader
    @Autowired lateinit var log: TransactionLog
    @Autowired lateinit var dataSource: DataSource

    private val active get() = dataSource.unwrap(HikariDataSource::class.java).hikariPoolMXBean.activeConnections

    @Test
    fun `every batch is its own read-only transaction and no connection is held between batches`() {
        val category = Category().also { it.name = "knives" }
        tx.executeWithoutResult { em.persist(category) }
        log.readOnlyFlags.clear()

        val first = loader.load(setOf(category.id))
        val heldBetweenBatches = active // a resolver that does not touch the database runs here
        val second = loader.load(setOf(category.id, UUID.randomUUID()))

        assertThat(log.readOnlyFlags).containsExactly(true, true)
        assertThat(heldBetweenBatches).isZero()
        assertThat(active).isZero()
        assertThat(first).containsKey(category.id)
        assertThat(second).hasSize(2)
    }
}

package ru.spliterash.core.data.read

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.LazyConnectionDataSourceProxy
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.data.DataTest
import ru.spliterash.core.data.config.SpCoreProperties
import ru.spliterash.core.test.PostgresServer
import javax.sql.DataSource

/** The replica is a second database with its own `marker` row: the label tells which one served a query. */
abstract class RoutingContract : DataTest() {
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var reads: ReadTransactions
    @Autowired lateinit var dataSource: DataSource

    protected fun mark(database: String, label: String) =
        PostgresServer.execute(database, "create table if not exists marker(label text); delete from marker; insert into marker values ('$label')")

    protected fun label() = jdbc.queryForObject("select label from marker", String::class.java)!!
}

@SpringBootTest(classes = [ReadApp::class])
class ReplicaRoutingTest : RoutingContract() {
    companion object {
        private val replicaUrl by lazy { PostgresServer.newDatabase() }

        @JvmStatic
        @DynamicPropertySource
        fun replica(registry: DynamicPropertyRegistry) {
            registry.add("sp-core.datasource.replica.url") { replicaUrl }
            registry.add("sp-core.datasource.replica.username") { PostgresServer.container.username }
            registry.add("sp-core.datasource.replica.password") { PostgresServer.container.password }
        }

        fun replicaDatabase() = replicaUrl.substringAfterLast('/')
    }

    @Autowired lateinit var properties: SpCoreProperties
    @Autowired lateinit var clock: ru.spliterash.core.test.MutableClock

    private fun markBoth() {
        mark(replicaDatabase(), "replica")
        tx.executeWithoutResult { jdbc.execute("create table if not exists marker(label text); delete from marker; insert into marker values ('primary')") }
        clock.advance(java.time.Duration.ofMinutes(1)) // the setup write must not keep reads on the primary
    }

    @Test
    fun `a read-only transaction reads the replica and a write goes to the primary`() {
        markBoth()

        assertThat(reads.readOnly { label() }).isEqualTo("replica")
        assertThat(tx.execute { label() }).isEqualTo("primary")
    }

    @Test
    fun `forcePrimary reads the primary even when the replica is configured`() {
        markBoth()
        assertThat(reads.forcePrimary { label() }).isEqualTo("primary")
        assertThat(reads.readOnly { label() }).isEqualTo("replica")
    }

    @Test
    fun `the data source is the lazy proxy and the replica is configured`() {
        assertThat(dataSource).isInstanceOf(LazyConnectionDataSourceProxy::class.java)
        assertThat(properties.datasource.replica.url).isEqualTo(replicaUrl)
    }
}

@SpringBootTest(classes = [ReadApp::class])
class NoReplicaRoutingTest : RoutingContract() {
    @Test
    fun `without a replica everything is the plain pool and goes to the primary`() {
        assertThat(dataSource).isNotInstanceOf(LazyConnectionDataSourceProxy::class.java)
        assertThat(dataSource.javaClass.name).contains("Hikari")

        tx.executeWithoutResult { jdbc.execute("create table if not exists marker(label text); delete from marker; insert into marker values ('primary')") }
        assertThat(reads.readOnly { label() }).isEqualTo("primary")
    }
}

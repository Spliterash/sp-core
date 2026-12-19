package ru.spliterash.core.data.read

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import ru.spliterash.core.test.PostgresServer
import java.time.Duration
import java.util.UUID

@SpringBootTest(classes = [ReadApp::class])
class StickyPrimaryTest : RoutingContract() {
    companion object {
        private val replicaUrl by lazy { PostgresServer.newDatabase() }

        @JvmStatic
        @DynamicPropertySource
        fun replica(registry: DynamicPropertyRegistry) {
            registry.add("sp-core.datasource.replica.url") { replicaUrl }
            registry.add("sp-core.datasource.replica.username") { PostgresServer.container.username }
            registry.add("sp-core.datasource.replica.password") { PostgresServer.container.password }
        }
    }

    @Autowired lateinit var clock: ru.spliterash.core.test.MutableClock
    @Autowired lateinit var author: TestAuthor
    @Autowired lateinit var policy: StickyPrimaryPolicy

    @BeforeEach
    fun marks() {
        mark(replicaUrl.substringAfterLast('/'), "replica")
        tx.executeWithoutResult { jdbc.execute("create table if not exists marker(label text); delete from marker; insert into marker values ('primary')") }
        author.id = UUID.randomUUID()
    }

    @Test
    fun `a read 100 ms after the author's write goes to the primary, after the window to the replica`() {
        tx.executeWithoutResult { jdbc.queryForObject("select 1", Int::class.java) }

        clock.advance(Duration.ofMillis(100))
        assertThat(reads.readOnly { label() }).isEqualTo("primary")

        clock.advance(Duration.ofSeconds(6))
        assertThat(reads.readOnly { label() }).isEqualTo("replica")
    }

    @Test
    fun `another user is not held on the primary`() {
        tx.executeWithoutResult { jdbc.queryForObject("select 1", Int::class.java) }
        author.id = UUID.randomUUID()

        assertThat(reads.readOnly { label() }).isEqualTo("replica")
    }

    @Test
    fun `a read-only transaction does not start the window`() {
        reads.readOnly { label() }
        assertThat(reads.readOnly { label() }).isEqualTo("replica")
    }

    @Test
    fun `the policy with a replica is the window policy, and the no-op one keeps no state`() {
        assertThat(policy).isInstanceOf(PrincipalWindowStickyPrimaryPolicy::class.java)

        NoopStickyPrimaryPolicy.onCommittedWrite()
        assertThat(NoopStickyPrimaryPolicy.mustUsePrimary()).isFalse()
        assertThat(NoopStickyPrimaryPolicy.javaClass.declaredFields.filter { !it.isSynthetic && it.name != "INSTANCE" }).isEmpty()
    }
}

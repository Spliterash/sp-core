package ru.spliterash.core.persistedqueries.app

import jakarta.persistence.EntityManager
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.annotations.ValidationFailedException
import ru.spliterash.core.persistedqueries.DatabasePersistedQueryStore
import ru.spliterash.core.persistedqueries.PersistedQueries
import ru.spliterash.core.persistedqueries.PersistedQueryItem
import ru.spliterash.core.persistedqueries.PersistedQueryStore
import ru.spliterash.core.persistedqueries.sha256
import ru.spliterash.core.test.MutableClock
import ru.spliterash.core.test.SpCoreTest
import java.time.Duration

@SpCoreTest(classes = [PqApp::class], properties = [
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.properties.hibernate.hbm2ddl.create_namespaces=true",
    "spring.flyway.enabled=false",
    "sp-core.persisted-queries.enabled=true",
], webEnvironment = SpringBootTest.WebEnvironment.NONE)
class UploadTest {
    @Autowired lateinit var queries: PersistedQueries
    @Autowired lateinit var store: PersistedQueryStore
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var em: EntityManager
    @Autowired lateinit var tm: PlatformTransactionManager
    @Autowired lateinit var clock: MutableClock

    private val a = "{ __typename }"
    private val b = "query B { __typename }"

    private fun count() = (em.createQuery("select count(q) from PersistedQuery q").singleResult as Long)

    @Test
    fun `the same manifest uploaded twice leaves one row per hash`() {
        val items = listOf(PersistedQueryItem(sha256(a), a), PersistedQueryItem(sha256(b), b))
        assertThat(tx.execute { queries.upload(items) }).isEqualTo(2)
        assertThat(tx.execute { queries.upload(items) }).isEqualTo(0)
        assertThat(tx.execute { count() }).isEqualTo(2)
        assertThat(store.find(sha256(a))).isEqualTo(a)
    }

    @Test
    fun `a wrong hash names the element and nothing is written`() {
        val items = listOf(PersistedQueryItem(sha256(a), a), PersistedQueryItem(sha256(b), b), PersistedQueryItem("0".repeat(64), "{ x }"))
        val e = assertThatThrownBy { tx.execute { queries.upload(items) } }.isInstanceOf(ValidationFailedException::class.java).actual() as ValidationFailedException
        assertThat(e.violations.single().path).containsExactly("queries", "2", "hash")
        assertThat(tx.execute { count() }).isZero()
    }

    @Test
    fun `a document that does not parse is a violation of its query`() {
        val broken = "{ unclosed"
        val e = assertThatThrownBy { tx.execute { queries.upload(listOf(PersistedQueryItem(sha256(broken), broken))) } }.isInstanceOf(ValidationFailedException::class.java).actual() as ValidationFailedException
        assertThat(e.violations.single().path).containsExactly("queries", "0", "query")
    }

    @Test
    fun `an upload through one replica is read by another, at the latest after the miss time`() {
        val other = DatabasePersistedQueryStore(em, tm, clock, Duration.ofSeconds(30), 100)
        assertThat(other.find(sha256(a))).isNull() // remembered as missing for 30 s
        tx.executeWithoutResult { queries.upload(listOf(PersistedQueryItem(sha256(a), a))) }
        assertThat(other.find(sha256(a))).isNull()
        clock.advance(Duration.ofSeconds(31))
        assertThat(other.find(sha256(a))).isEqualTo(a)
        val fresh = DatabasePersistedQueryStore(em, tm, clock, Duration.ofSeconds(30), 100)
        tx.executeWithoutResult { queries.upload(listOf(PersistedQueryItem(sha256(b), b))) }
        assertThat(fresh.find(sha256(b))).describedAs("the first lookup goes to the database").isEqualTo(b)
    }

    @Test
    fun `reload is refused for the database storage`() {
        assertThatThrownBy { queries.reload() }.isInstanceOf(ValidationFailedException::class.java)
    }
}

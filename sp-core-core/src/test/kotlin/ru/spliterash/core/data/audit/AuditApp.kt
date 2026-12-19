package ru.spliterash.core.data.audit

import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.persistence.autoconfigure.EntityScan
import org.springframework.context.annotation.Bean
import ru.spliterash.core.data.audit.model.Doc
import ru.spliterash.core.data.audit.model2.AccountItem
import ru.spliterash.core.test.MutableClock
import java.time.Instant
import java.util.UUID

/** The actor of the test: set the fields to act as somebody else. */
class TestActor : AuditContextProvider {
    @Volatile var author: UUID? = null
    @Volatile var request: String? = null

    override fun authorId() = author

    override fun requestId() = request
}

@SpringBootConfiguration
@EnableAutoConfiguration
@EntityScan(basePackageClasses = [Doc::class])
class AuditApp {
    @Bean
    fun clock() = MutableClock(Instant.parse("2026-01-01T00:00:00Z"))

    @Bean
    fun actor() = TestActor()
}

@SpringBootConfiguration
@EnableAutoConfiguration
@EntityScan(basePackageClasses = [AccountItem::class])
class ForbiddenAuditApp

@org.springframework.test.context.TestPropertySource(properties = ["db-scheduler.enabled=false"])
abstract class AuditTest : ru.spliterash.core.data.DataTest() {
    @jakarta.persistence.PersistenceContext lateinit var em: jakarta.persistence.EntityManager
    @org.springframework.beans.factory.annotation.Autowired lateinit var tx: org.springframework.transaction.support.TransactionTemplate
    @org.springframework.beans.factory.annotation.Autowired lateinit var jdbc: org.springframework.jdbc.core.JdbcTemplate
    @org.springframework.beans.factory.annotation.Autowired lateinit var actor: TestActor

    @org.junit.jupiter.api.BeforeEach
    fun cleanAudit() {
        jdbc.execute("truncate pin, doc, plain, person, history.doc_aud, history.revinfo cascade")
        actor.author = null
        actor.request = null
    }

    protected fun newDoc(title: String, price: Int = 0, owner: ru.spliterash.core.data.audit.model.Person? = null) =
        ru.spliterash.core.data.audit.model.Doc().also { it.title = title; it.price = price; it.owner = owner }.also { doc -> tx.executeWithoutResult { em.persist(doc) } }

    protected fun change(id: UUID, change: (ru.spliterash.core.data.audit.model.Doc) -> Unit) =
        tx.executeWithoutResult { change(em.find(ru.spliterash.core.data.audit.model.Doc::class.java, id)) }

    protected fun revisionCount() = jdbc.queryForObject("select count(*) from history.revinfo", Int::class.java)!!
}

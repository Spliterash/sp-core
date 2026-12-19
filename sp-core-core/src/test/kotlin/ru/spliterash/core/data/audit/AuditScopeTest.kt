package ru.spliterash.core.data.audit

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.ConfigurableApplicationContext
import ru.spliterash.core.data.audit.model.Doc
import ru.spliterash.core.data.audit.model.Plain

@SpringBootTest(classes = [AuditApp::class])
class AuditScopeTest : AuditTest() {
    @Autowired lateinit var context: ConfigurableApplicationContext

    @Test
    fun `a change of a not audited entity writes nothing to history`() {
        val plain = Plain().also { it.note = "n" }
        tx.executeWithoutResult { em.persist(plain) }
        tx.executeWithoutResult { em.find(Plain::class.java, plain.id).note = "changed" }
        tx.executeWithoutResult { em.remove(em.find(Plain::class.java, plain.id)) }

        assertThat(revisionCount()).isZero()
        assertThat(jdbc.queryForObject("select count(*) from history.doc_aud", Int::class.java)).isZero()
    }

    @Test
    fun `audit on a forbidden entity stops the startup and names it`() {
        val env = context.environment

        assertThatThrownBy {
            SpringApplicationBuilder(ForbiddenAuditApp::class.java).run(
                "--spring.main.web-application-type=none",
                "--spring.datasource.url=${env.getProperty("spring.datasource.url")}",
                "--spring.datasource.username=${env.getProperty("spring.datasource.username")}",
                "--spring.datasource.password=${env.getProperty("spring.datasource.password")}",
                "--spring.jpa.hibernate.ddl-auto=none",
                "--spring.flyway.enabled=false",
                "--db-scheduler.enabled=false",
            ).close()
        }.hasStackTraceContaining("AccountItem")
    }

    @Test
    fun `changing one field marks only that field, deleting keeps the full snapshot`() {
        val doc = newDoc("title", price = 10)

        change(doc.id) { it.price = 20 }

        val flags = jdbc.queryForMap("select price_mod, title_mod from history.doc_aud order by rev desc limit 1")
        assertThat(flags["price_mod"]).isEqualTo(true)
        assertThat(flags["title_mod"]).isEqualTo(false)

        tx.executeWithoutResult { em.remove(em.find(Doc::class.java, doc.id)) }

        val last = jdbc.queryForMap("select revtype, title, price from history.doc_aud order by rev desc limit 1")
        assertThat((last["revtype"] as Number).toInt()).isEqualTo(2)
        assertThat(last["title"]).isEqualTo("title")
        assertThat(last["price"]).isEqualTo(20)
    }
}

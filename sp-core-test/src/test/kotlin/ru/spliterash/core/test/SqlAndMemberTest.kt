package ru.spliterash.core.test

import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.transaction.support.TransactionTemplate

class TemplateApplied
class VersionConflict

class ExpectMemberTest {
    private val conflict = GraphQlResult(
        mapOf("data" to mapOf("applyTemplate" to mapOf("__typename" to "VersionConflict", "code" to "VERSION_CONFLICT", "message" to "stale"))),
    )

    @Test
    fun `a wrong member fails with the typename and the code`() {
        // region:expect-member
        assertThatThrownBy { conflict.expectMember<TemplateApplied>() }
            .isInstanceOf(AssertionError::class.java)
            .hasMessageContaining("VersionConflict")
            .hasMessageContaining("VERSION_CONFLICT")
        // endregion:expect-member
    }

    @Test
    fun `the expected member is returned`() {
        assertThat(conflict.expectMember<VersionConflict>("applyTemplate")["code"]).isEqualTo("VERSION_CONFLICT")
    }
}

@SpCoreTest(classes = [KitApp::class], properties = [KIT_PROPERTIES_DDL, "spring.flyway.enabled=false", "spring.sql.init.mode=always", "spring.sql.init.schema-locations=classpath:META-INF/sp-core/static/after/scheduled_tasks.sql", "spring.jpa.defer-datasource-initialization=true"], webEnvironment = SpringBootTest.WebEnvironment.NONE)
class SqlMeasureTest {
    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate

    @Test
    fun `one select and one insert are counted apart`() {
        // region:measure-sql
        val measure = measureSql {
            tx.executeWithoutResult {
                em.createQuery("select n from Note n", Note::class.java).resultList
                em.persist(Note().also { it.title = "counted" })
                em.flush()
            }
        }
        assertThat(measure.reads).isEqualTo(1)
        assertThat(measure.writes).isEqualTo(1)
        // endregion:measure-sql
    }

    @Test
    fun `one container serves every class`() {
        assertThat(PostgresServer.starts.get()).isEqualTo(1)
    }
}

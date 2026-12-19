package ru.spliterash.core.gradle.functional

import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RawQueryRuleTest {
    private fun project(source: String) = applicationProject().file("src/main/kotlin/app/Repo.kt", source)

    @Test
    fun `a query built from a string fails the build with class and method`() {
        val result = project("""
            package app
            import jakarta.persistence.EntityManager
            class Repo(private val em: EntityManager) { fun loadAll() = em.createQuery("from Order") }
        """).buildAndFail("spCoreAssembleSchema")
        assertTrue("app.Repo.loadAll" in result.output, result.output)
        assertTrue("EntityManager.createQuery(String)" in result.output, result.output)
        assertTrue("Criteria" in result.output, result.output)
    }

    @Test
    fun `native queries and the Spring Data Query annotation fail too`() {
        val result = project("""
            package app
            import jakarta.persistence.EntityManager
            import org.springframework.data.jpa.repository.Query
            class Repo(private val em: EntityManager) {
                fun nativeOne() = em.createNativeQuery("select 1")
                @Query("select o from Order o") fun annotated() = 1
            }
        """).buildAndFail("spCoreAssembleSchema")
        assertTrue("app.Repo.nativeOne" in result.output, result.output)
        assertTrue("app.Repo.annotated" in result.output && "@Query" in result.output, result.output)
    }

    @Test
    fun `only Criteria queries build`() {
        val result = project("""
            package app
            import jakarta.persistence.EntityManager
            import jakarta.persistence.criteria.CriteriaQuery
            class Repo(private val em: EntityManager) { fun load(query: CriteriaQuery<String>) = em.createQuery(query) }
        """).build("spCoreAssembleSchema")
        assertEquals(TaskOutcome.SUCCESS, result.task(":spCoreAssembleSchema")!!.outcome, result.output)
    }

    @Test
    fun `the internal sql package of sp-core is allowed`() {
        val result = project("""
            package ru.spliterash.core.internal.sql
            import jakarta.persistence.EntityManager
            class Sequences(private val em: EntityManager) { fun next() = em.createNativeQuery("select nextval('x')") }
        """).build("spCoreAssembleSchema")
        assertFalse("raw query" in result.output, result.output)
        assertEquals(TaskOutcome.SUCCESS, result.task(":spCoreAssembleSchema")!!.outcome, result.output)
    }
}

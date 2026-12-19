package ru.spliterash.core.annotations

import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

/** The annotations module is on the classpath of every module and of the build plugin: it may not bring Spring or Hibernate. */
class NoFrameworkDependenciesTest {
    @Test
    fun `neither Spring nor Hibernate nor JPA are on the classpath of the module`() {
        listOf("org.springframework.beans.factory.BeanFactory", "org.hibernate.Session", "jakarta.persistence.Entity").forEach {
            assertThrows(ClassNotFoundException::class.java, { Class.forName(it) }, it)
        }
    }
}

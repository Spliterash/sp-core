package ru.spliterash.core.test

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.sql.DriverManager

class PostgresSmokeTest {
    @Test
    fun `the shared container is PostgreSQL 17`() {
        val c = PostgresServer.container
        DriverManager.getConnection(c.jdbcUrl, c.username, c.password).use { conn ->
            val version = conn.createStatement().use { s -> s.executeQuery("select version()").use { rs -> rs.next(); rs.getString(1) } }
            assertTrue(version.startsWith("PostgreSQL 17"), version)
        }
    }

    @Test
    fun `every database is separate`() {
        val a = PostgresServer.newDatabase()
        val b = PostgresServer.newDatabase()
        assertTrue(a != b)
    }
}

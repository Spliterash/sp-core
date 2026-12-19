package ru.spliterash.core.internal.sql

import jakarta.persistence.EntityManager
import org.hibernate.Session

/** The next value of a PostgreSQL sequence; the one place where application data needs `nextval`, so it needs no raw query in application code. */
class SequenceValues(private val entityManager: EntityManager) {
    fun next(sequence: String): Long = entityManager.unwrap(Session::class.java).doReturningWork { connection ->
        connection.prepareStatement("select nextval(?::regclass)").use { statement ->
            statement.setString(1, sequence)
            statement.executeQuery().use { rs -> rs.next(); rs.getLong(1) }
        }
    }
}

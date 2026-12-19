package ru.spliterash.core.persistedqueries

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import ru.spliterash.core.data.entity.BaseEntity

/** A text of the `DB` storage under the SHA-256 of the text. */
@Entity
@Table(name = "persisted_query")
class PersistedQuery : BaseEntity() {
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "hash", length = 64, nullable = false, unique = true)
    lateinit var hash: String

    @Column(name = "query", nullable = false, columnDefinition = "text")
    lateinit var query: String
}

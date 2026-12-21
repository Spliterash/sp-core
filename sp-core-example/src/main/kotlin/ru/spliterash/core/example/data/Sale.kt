package ru.spliterash.core.example.data

import jakarta.persistence.Entity
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import ru.spliterash.core.data.entity.BaseEntity

/** A measurement with free-form dimensions in a `jsonb` column. */
@Entity
class Sale : BaseEntity() {
    var amount: Int = 0

    @JdbcTypeCode(SqlTypes.JSON)
    var dims: Map<String, String> = emptyMap()
}

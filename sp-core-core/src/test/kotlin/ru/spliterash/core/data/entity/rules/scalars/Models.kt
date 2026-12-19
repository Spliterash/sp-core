package ru.spliterash.core.data.entity.rules.scalars

import jakarta.persistence.ElementCollection
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.ManyToOne
import jakarta.persistence.OneToMany
import jakarta.persistence.OneToOne
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import ru.spliterash.core.data.entity.BaseEntity

@Entity(name = "WithScalarArrays")
class WithScalarArrays : BaseEntity() {
    @JdbcTypeCode(SqlTypes.ARRAY)
    var tags: List<String> = emptyList()

    @ManyToOne(fetch = FetchType.LAZY)
    var self: WithScalarArrays? = null
}

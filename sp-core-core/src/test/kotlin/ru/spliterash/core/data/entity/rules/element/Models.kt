package ru.spliterash.core.data.entity.rules.element

import jakarta.persistence.ElementCollection
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.ManyToOne
import jakarta.persistence.OneToMany
import jakarta.persistence.OneToOne
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import ru.spliterash.core.data.entity.BaseEntity

@Entity(name = "WithElementCollection")
class WithElementCollection : BaseEntity() {
    @ElementCollection
    var labels: MutableSet<String> = mutableSetOf()
}

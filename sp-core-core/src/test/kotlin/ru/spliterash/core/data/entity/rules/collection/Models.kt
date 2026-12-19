package ru.spliterash.core.data.entity.rules.collection

import jakarta.persistence.ElementCollection
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.ManyToOne
import jakarta.persistence.OneToMany
import jakarta.persistence.OneToOne
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import ru.spliterash.core.data.entity.BaseEntity

@Entity(name = "ParentWithList")
class ParentWithList : BaseEntity() {
    @OneToMany(mappedBy = "parent")
    var children: MutableList<ChildOfList> = mutableListOf()
}

@Entity(name = "ChildOfList")
class ChildOfList : BaseEntity() {
    @ManyToOne(fetch = FetchType.LAZY)
    var parent: ParentWithList? = null
}

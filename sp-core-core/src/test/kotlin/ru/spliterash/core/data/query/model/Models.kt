package ru.spliterash.core.data.query.model

import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.ManyToOne
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import ru.spliterash.core.data.entity.BaseEntity

@Entity
class Folder : BaseEntity() {
    lateinit var name: String
}

@Entity
class Note : BaseEntity() {
    lateinit var title: String

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    lateinit var folder: Folder
}

@Entity
class Metric : BaseEntity() {
    var amount: Int = 0

    @JdbcTypeCode(SqlTypes.JSON)
    var dims: Map<String, String> = emptyMap()
}

@Entity
class Item : BaseEntity() {
    lateinit var title: String
}

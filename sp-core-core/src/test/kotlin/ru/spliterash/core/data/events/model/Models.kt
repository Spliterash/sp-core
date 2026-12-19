package ru.spliterash.core.data.events.model

import jakarta.persistence.Entity
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import ru.spliterash.core.data.entity.BaseEntity

@Entity
class Tag : BaseEntity() {
    lateinit var name: String
}

@Entity
class Note : BaseEntity() {
    lateinit var text: String
}

@Entity
@Table(uniqueConstraints = [UniqueConstraint(columnNames = ["slot"])])
class Hit : BaseEntity() {
    lateinit var slot: String
    var count: Int = 0
}

package ru.spliterash.core.data.read.model

import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.ManyToOne
import ru.spliterash.core.data.entity.BaseEntity

@Entity
class Shelf : BaseEntity() {
    lateinit var label: String
}

@Entity
class Book : BaseEntity() {
    lateinit var title: String

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    lateinit var shelf: Shelf
}

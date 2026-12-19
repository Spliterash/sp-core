package ru.spliterash.core.data.migration.model

import jakarta.persistence.Entity
import ru.spliterash.core.data.entity.BaseEntity

@Entity
class Gadget : BaseEntity() {
    lateinit var name: String
    var price: Int = 0
}

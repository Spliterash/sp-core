package ru.spliterash.core.example.data

import jakarta.persistence.Entity
import ru.spliterash.core.data.entity.BaseEntity

@Entity
class Category : BaseEntity() {
    lateinit var name: String
}

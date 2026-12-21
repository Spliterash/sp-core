package ru.spliterash.core.example.data

import jakarta.persistence.Entity
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import ru.spliterash.core.data.entity.BaseEntity

/** A claim of a one-time bonus: the unique slot is the "only once" gate. */
@Entity
@Table(uniqueConstraints = [UniqueConstraint(columnNames = ["slot"])])
class BonusClaim : BaseEntity() {
    lateinit var slot: String
}

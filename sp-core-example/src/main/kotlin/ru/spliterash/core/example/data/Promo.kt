package ru.spliterash.core.example.data

import jakarta.persistence.Entity
import org.hibernate.envers.Audited
import ru.spliterash.core.data.entity.BaseEntity

/** An entity whose changes are recorded: who, when and what changed can be read back, and a change can be undone. */
@Entity
@Audited
class Promo : BaseEntity() {
    lateinit var title: String
    var discount: Int = 0
}

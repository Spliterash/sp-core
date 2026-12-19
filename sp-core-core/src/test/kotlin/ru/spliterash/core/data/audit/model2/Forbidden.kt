package ru.spliterash.core.data.audit.model2

import jakarta.persistence.Entity
import org.hibernate.envers.Audited
import ru.spliterash.core.data.entity.BaseEntity

/** Audit of such a high-volume game entity is forbidden: the application must not start. */
@Entity
@Audited
class AccountItem : BaseEntity() {
    lateinit var name: String
}

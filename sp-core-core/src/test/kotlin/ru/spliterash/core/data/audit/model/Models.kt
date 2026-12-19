package ru.spliterash.core.data.audit.model

import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.ManyToOne
import org.hibernate.envers.Audited
import org.hibernate.envers.RelationTargetAuditMode
import ru.spliterash.core.data.entity.BaseEntity

@Entity
class Person : BaseEntity() {
    lateinit var name: String
}

@Entity
@Audited
class Doc : BaseEntity() {
    lateinit var title: String
    var price: Int = 0

    @ManyToOne(fetch = FetchType.LAZY)
    @Audited(targetAuditMode = RelationTargetAuditMode.NOT_AUDITED)
    var owner: Person? = null
}

/** Not audited: its changes must leave no trace in `history`. */
@Entity
class Plain : BaseEntity() {
    lateinit var note: String
}

/** Points to an audited record; the reason a delete of that record can be blocked. */
@Entity
class Pin : BaseEntity() {
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    lateinit var doc: Doc
}

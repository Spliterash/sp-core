package ru.spliterash.core.data.concurrency.model

import jakarta.persistence.Entity
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import org.hibernate.envers.Audited
import ru.spliterash.core.data.entity.BaseEntity

@Entity
class Account : BaseEntity() {
    lateinit var name: String
    var balance: Int = 0
}

@Entity
@Table(uniqueConstraints = [UniqueConstraint(columnNames = ["slot"])])
class Gate : BaseEntity() {
    lateinit var slot: String
    lateinit var payload: String

    @jakarta.persistence.ManyToOne(fetch = jakarta.persistence.FetchType.LAZY)
    var owner: Account? = null

    var hits: Int = 0

    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    var tags: Map<String, String> = emptyMap()
}

@Entity
@Audited
class AuditedCounter : BaseEntity() {
    var hits: Int = 0
}

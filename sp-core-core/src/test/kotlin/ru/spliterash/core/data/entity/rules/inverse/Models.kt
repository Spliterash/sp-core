package ru.spliterash.core.data.entity.rules.inverse

import jakarta.persistence.ElementCollection
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.ManyToOne
import jakarta.persistence.OneToMany
import jakarta.persistence.OneToOne
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import ru.spliterash.core.data.entity.BaseEntity

@Entity(name = "InverseOwner")
class InverseOwner : BaseEntity() {
    @OneToOne(mappedBy = "owner")
    var detail: InverseDetail? = null
}

@Entity(name = "InverseDetail")
class InverseDetail : BaseEntity() {
    @OneToOne(fetch = FetchType.LAZY)
    var owner: InverseOwner? = null
}

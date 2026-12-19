package ru.spliterash.core.data.query.model

import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.ManyToOne
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import ru.spliterash.core.data.entity.BaseEntity
import java.util.UUID

@Entity
class SpikeCategory : BaseEntity() {
    lateinit var key: String
}

data class SpikeReward(val packId: UUID, val amount: Int = 1)

@Entity
class SpikeProduct : BaseEntity() {
    lateinit var name: String
    var price: Long = 0

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    lateinit var category: SpikeCategory

    @JdbcTypeCode(SqlTypes.JSON)
    var rewards: List<SpikeReward> = emptyList()
}

package ru.spliterash.core.example.api

import jakarta.persistence.Entity
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import ru.spliterash.core.annotations.Api
import ru.spliterash.core.annotations.ApiMutation
import ru.spliterash.core.annotations.Input
import ru.spliterash.core.data.entity.BaseEntity

@Entity
@Api(mutations = [ApiMutation.CREATE, ApiMutation.UPDATE, ApiMutation.DELETE], subscribe = true)
class RewardPack : BaseEntity() {
    @Input
    lateinit var name: String

    @Input
    @JdbcTypeCode(SqlTypes.JSON)
    lateinit var content: List<ProductContent>
}

package ru.spliterash.core.example

import jakarta.persistence.Entity
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import ru.spliterash.core.annotations.Api
import ru.spliterash.core.annotations.ApiMutation
import ru.spliterash.core.annotations.Input
import ru.spliterash.core.data.entity.BaseEntity

@Api(mutations = [ApiMutation.CREATE])
@Entity
class Wallet : BaseEntity() {
    @Input
    var balance: Int = 0

    @JdbcTypeCode(SqlTypes.JSON)
    var settings: WalletSettings = WalletSettings("main")
}

package ru.spliterash.core.example

import jakarta.persistence.Entity
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import ru.spliterash.core.annotations.Api
import ru.spliterash.core.annotations.ApiMutation
import ru.spliterash.core.annotations.Input
import ru.spliterash.core.data.entity.BaseEntity

/** Kotlin data class stored in a JSON column; `currency` has a default, so old rows without it still load. */
/** `map`, `path`, `v` and `raw` are names the generated decoder once used for its own locals: a field with such a name must still decode. */
data class WalletSettings(val title: String, val currency: String = "RUB", val map: String? = null, val path: String? = null, val v: String? = null, val raw: String? = null)

@Api(mutations = [ApiMutation.CREATE])
@Entity
class Wallet : BaseEntity() {
    @Input
    var balance: Int = 0

    @JdbcTypeCode(SqlTypes.JSON)
    var settings: WalletSettings = WalletSettings("main")
}

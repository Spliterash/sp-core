package ru.spliterash.core.example

import jakarta.persistence.Entity
import jakarta.persistence.Id
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import ru.spliterash.core.annotations.Api
import java.util.UUID

/** Kotlin data class stored in a JSON column; `currency` has a default, so old rows without it still load. */
data class WalletSettings(val title: String, val currency: String = "RUB")

@Api
@Entity
class Wallet {
    @Id
    var id: UUID = UUID.randomUUID()
    var balance: Int = 0

    @JdbcTypeCode(SqlTypes.JSON)
    var settings: WalletSettings = WalletSettings("main")
}

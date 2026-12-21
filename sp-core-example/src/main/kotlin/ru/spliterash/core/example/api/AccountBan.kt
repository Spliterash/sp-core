package ru.spliterash.core.example.api

import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.ManyToOne
import ru.spliterash.core.annotations.Api
import ru.spliterash.core.annotations.ApiMutation
import ru.spliterash.core.annotations.Connection
import ru.spliterash.core.annotations.Input
import ru.spliterash.core.annotations.Restricted
import ru.spliterash.core.data.entity.BaseEntity

/** A ban: the reason is public, what the staff wrote is closed, and the anti-cheat log is closed more. */
@Entity
@Api(mutations = [ApiMutation.CREATE, ApiMutation.UPDATE, ApiMutation.DELETE])
class AccountBan : BaseEntity() {
    @Input
    @Connection("banRecords")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
        lateinit var account: Account

    @Input
    lateinit var reason: String

    @Input
    var active: Boolean = true

    @Input
    @Restricted
    var staffReason: String? = null

    @Restricted
    var anticheatLog: String? = null
}

package ru.spliterash.core.example.api

import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.ForeignKey
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import ru.spliterash.core.annotations.Api
import ru.spliterash.core.annotations.ApiMutation
import ru.spliterash.core.annotations.ApiSubscription
import ru.spliterash.core.annotations.Connection
import ru.spliterash.core.annotations.Input
import ru.spliterash.core.annotations.Restricted
import ru.spliterash.core.data.entity.BaseEntity

/** The id of an account is the `sub` of its token; `mail` is closed: it is read through `fields.mail.read`. */
@Entity
@Api(mutations = [ApiMutation.CREATE, ApiMutation.UPDATE])
class Account : BaseEntity() {
    @Input
    lateinit var nickname: String

    @Input
    @Restricted
    var mail: String? = null
}

/** Private to its account: a role grants it with the condition `account.id == $currentAccountId`. */
@Entity
@Api(mutations = [ApiMutation.CREATE, ApiMutation.UPDATE, ApiMutation.DELETE])
@ApiSubscription(AccountSetting::class, "accountSettingChanged")
class AccountSetting : BaseEntity() {
    @Input
    @Connection("ownSettings")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(foreignKey = ForeignKey(name = "fk_account_setting_account"))
    lateinit var account: Account

    @Input
    lateinit var name: String

    @Input
    var value: String? = null
}

/** A ban: the reason is public, what the staff wrote is closed, and the anti-cheat log is closed more. */
@Entity
@Api(mutations = [ApiMutation.CREATE, ApiMutation.UPDATE, ApiMutation.DELETE])
class AccountBan : BaseEntity() {
    @Input
    @Connection("banRecords")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(foreignKey = ForeignKey(name = "fk_account_ban_account"))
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

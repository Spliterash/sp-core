package ru.spliterash.core.example.api

import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.ManyToOne
import ru.spliterash.core.annotations.Api
import ru.spliterash.core.annotations.ApiMutation
import ru.spliterash.core.annotations.ApiSubscription
import ru.spliterash.core.annotations.Connection
import ru.spliterash.core.annotations.Input
import ru.spliterash.core.data.entity.BaseEntity

/** Private to its account: a role grants it with the condition `account.id == $currentAccountId`. */
@Entity
@Api(mutations = [ApiMutation.CREATE, ApiMutation.UPDATE, ApiMutation.DELETE], subscribe = true)
@ApiSubscription(AccountSetting::class, "accountSettingChanged")
class AccountSetting : BaseEntity() {
    @Input
    @Connection("ownSettings", restricted = true)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
        lateinit var account: Account

    @Input
    lateinit var name: String

    @Input
    var value: String? = null
}

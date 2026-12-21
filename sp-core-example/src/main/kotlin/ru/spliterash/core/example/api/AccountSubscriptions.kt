package ru.spliterash.core.example.api

import org.springframework.graphql.data.method.annotation.SubscriptionMapping
import org.springframework.stereotype.Controller
import reactor.core.publisher.Flux
import ru.spliterash.core.graphql.EntitySubscriptionEngine

/** The engine checks `AccountSetting.subscriptions.accountSettingChanged` on opening and `AccountSetting.read` on every event. */
@Controller
class AccountSubscriptions(private val subscriptions: EntitySubscriptionEngine) {
    @SubscriptionMapping
    fun accountSettingChanged(): Flux<AccountSetting> = subscriptions.changes(AccountSettingPermissions.Subscriptions.AccountSettingChanged, AccountSetting::class.java)
}

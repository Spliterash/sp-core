package ru.spliterash.core.example.api

import org.springframework.graphql.data.method.annotation.SubscriptionMapping
import org.springframework.stereotype.Controller
import reactor.core.publisher.Flux
import ru.spliterash.core.graphql.SubscriptionGuard

/** The guard checks `AccountSetting.subscriptions.accountSettingChanged` on opening and `AccountSetting.read` on every event. */
@Controller
class AccountSubscriptions(private val guard: SubscriptionGuard) {
    @SubscriptionMapping
    fun accountSettingChanged(): Flux<AccountSetting> = guard.changes(AccountSettingPermissions.Subscriptions.AccountSettingChanged, AccountSetting::class.java)
}

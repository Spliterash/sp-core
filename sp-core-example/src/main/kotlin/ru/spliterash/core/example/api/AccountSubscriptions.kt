package ru.spliterash.core.example.api

import ru.spliterash.core.security.principal.CurrentPrincipal
import org.springframework.graphql.data.method.annotation.SubscriptionMapping
import org.springframework.stereotype.Controller
import reactor.core.publisher.Flux
import ru.spliterash.core.graphql.EntitySubscriptionEngine

/** The engine checks `AccountSetting.subscriptions.accountSettingChanged` and that the caller may read everything the filter selects. */
@Controller
class AccountSubscriptions(private val subscriptions: EntitySubscriptionEngine) {
    @SubscriptionMapping
    fun accountSettingChanged(): Flux<AccountSetting> = subscriptions.changes(
        AccountSettingPermissions.Subscriptions.AccountSettingChanged, AccountSetting::class.java,
        mapOf(AccountSetting::account.name to mapOf(Account::id.name to mapOf("eq" to CurrentPrincipal.get().accountId?.toString()))),
    )
}

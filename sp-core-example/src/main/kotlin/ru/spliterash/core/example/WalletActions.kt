package ru.spliterash.core.example

import org.springframework.stereotype.Component
import ru.spliterash.core.annotations.Action
import ru.spliterash.core.annotations.EntityActions

@Component
class WalletActions : EntityActions<Wallet> {
    /** An action on one wallet: loaded, permission and version checked by the generated mutation. */
    @Action
    fun zeroing(wallet: Wallet) {
        wallet.balance = 0
    }

    /** An action argument may be a data class: the schema gets `input WalletSettingsInput` and the generated mutation decodes it with the path of every violation. */
    @Action
    fun configure(wallet: Wallet, settings: WalletSettings) {
        wallet.settings = settings
    }
}

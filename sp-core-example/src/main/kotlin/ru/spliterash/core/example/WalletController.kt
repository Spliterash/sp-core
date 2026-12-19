package ru.spliterash.core.example

import jakarta.persistence.EntityManager
import org.springframework.context.annotation.Primary
import org.springframework.stereotype.Component
import ru.spliterash.core.annotations.Action
import ru.spliterash.core.annotations.EntityActions
import ru.spliterash.core.annotations.GlobalActions
import java.util.UUID

/** Operations without an entity argument: the errors of each are derived from the bytecode of the cases it calls. */
@Component
class WalletOperations(private val charge: ChargeWallet) : GlobalActions {
    /** Mutation `chargeWallet`: the errors are `NoMoney` and `WalletNotFound`, nothing is declared here. An argument named `id` is an ordinary argument of a global action. */
    @Action
    fun chargeWallet(id: UUID, amount: Int): Wallet = charge(id, amount)
}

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

@Component
@Primary
class JpaWalletStore(private val entityManager: EntityManager) : WalletStore {
    override fun find(id: UUID): Wallet? = entityManager.find(Wallet::class.java, id)
}

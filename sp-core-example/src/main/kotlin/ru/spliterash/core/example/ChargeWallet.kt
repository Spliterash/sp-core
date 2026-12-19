package ru.spliterash.core.example

import org.springframework.stereotype.Component
import java.util.UUID

/** Business case: takes money from a wallet or fails with a domain error. */
@Component
class ChargeWallet(private val wallets: WalletStore) {
    operator fun invoke(walletId: UUID, amount: Int): Wallet {
        val wallet = wallets.find(walletId) ?: throw WalletNotFoundException()
        if (wallet.balance < amount) throw NoMoneyException()
        wallet.balance -= amount
        return wallet
    }
}

/** Where wallets come from; the example keeps it abstract so the pipeline needs no database. */
interface WalletStore {
    fun find(id: UUID): Wallet?
}

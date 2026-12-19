package ru.spliterash.core.example

import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.MutationMapping
import org.springframework.stereotype.Controller
import ru.spliterash.core.annotations.Action
import java.util.UUID

data class ChargeInput(val walletId: UUID, val amount: Int)

@Controller
class WalletController(private val charge: ChargeWallet) {
    /** The errors of this mutation are derived from the bytecode of [ChargeWallet]; nothing is declared here. */
    @MutationMapping
    fun charge(@Argument input: ChargeInput): Wallet = charge(input.walletId, input.amount)

    /** An action is an entry point of the analysis too; its errors only go to the manifest. */
    @Action
    fun zeroing(wallet: Wallet) {
        wallet.balance = 0
    }
}

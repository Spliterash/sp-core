package ru.spliterash.core.example

import org.springframework.stereotype.Component
import ru.spliterash.core.annotations.Action
import ru.spliterash.core.annotations.GlobalActions
import java.util.UUID

/** Operations without an entity argument: the errors of each are derived from the bytecode of the cases it calls. */
@Component
class WalletOperations(private val charge: ChargeWallet) : GlobalActions {
    /** Mutation `chargeWallet`: the errors are `NoMoney` and `WalletNotFound`, nothing is declared here. An argument named `id` is an ordinary argument of a global action. */
    @Action
    fun chargeWallet(id: UUID, amount: Int): Wallet = charge(id, amount)

    /** Answers with an object that is not stored anywhere. */
    @Action
    fun previewCharge(balance: Int, amount: Int): ChargePreview = ChargePreview(balance - amount, amount <= balance)
}

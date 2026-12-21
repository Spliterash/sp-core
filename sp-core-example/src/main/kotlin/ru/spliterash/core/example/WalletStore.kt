package ru.spliterash.core.example

import java.util.UUID

/** Where wallets come from; the example keeps it abstract so the pipeline needs no database. */
interface WalletStore {
    fun find(id: UUID): Wallet?
}

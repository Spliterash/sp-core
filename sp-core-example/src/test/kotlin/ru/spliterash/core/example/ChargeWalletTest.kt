package ru.spliterash.core.example

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.UUID

class ChargeWalletTest {
    private val wallet = Wallet().apply { id = UUID.randomUUID(); balance = 10 }
    private val charge = ChargeWallet(object : WalletStore {
        override fun find(id: UUID): Wallet? = wallet.takeIf { it.id == id }
    })

    @Test
    fun `charge takes the money`() {
        assertEquals(7, charge(wallet.id, 3).balance)
    }

    @Test
    fun `not enough money is a domain error with a code`() {
        val e = assertThrows<NoMoneyException> { charge(wallet.id, 11) }
        assertEquals("NO_MONEY", e.code)
    }

    @Test
    fun `unknown wallet is a standard error`() {
        assertEquals("WALLET_NOT_FOUND", assertThrows<WalletNotFoundException> { charge(UUID.randomUUID(), 1) }.code)
    }
}

package ru.spliterash.core.example

import ru.spliterash.core.annotations.CommonErrorException
import ru.spliterash.core.annotations.DomainErrorException

/** Domain error: code `NO_MONEY`, GraphQL type `NoMoney`. */
class NoMoneyException : DomainErrorException("Not enough money")

/** Standard error: code `WALLET_NOT_FOUND`, GraphQL type `WalletNotFound`. */
class WalletNotFoundException : CommonErrorException("Wallet not found")

package ru.spliterash.core.example

import ru.spliterash.core.annotations.CommonErrorException

/** Standard error: code `WALLET_NOT_FOUND`, GraphQL type `WalletNotFound`. */
class WalletNotFoundException : CommonErrorException("Wallet not found")

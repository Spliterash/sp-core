package ru.spliterash.core.example

import ru.spliterash.core.annotations.DomainErrorException

/** Domain error: code `NO_MONEY`, GraphQL type `NoMoney`. */
class NoMoneyException : DomainErrorException("Not enough money")

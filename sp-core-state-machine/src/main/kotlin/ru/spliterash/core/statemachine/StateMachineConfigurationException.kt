package ru.spliterash.core.statemachine

/** A misuse of a machine: an event outside a transaction, a table that is not valid. */
class StateMachineConfigurationException(message: String) : IllegalStateException(message)

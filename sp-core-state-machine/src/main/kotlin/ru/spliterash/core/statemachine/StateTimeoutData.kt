package ru.spliterash.core.statemachine

import java.time.Instant

/** The data of a timer task: which entry into which state it was set for. */
data class StateTimeoutData(val state: String = "", val enteredAt: Instant = Instant.EPOCH)

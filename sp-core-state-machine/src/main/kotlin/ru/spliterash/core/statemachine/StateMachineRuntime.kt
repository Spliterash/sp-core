package ru.spliterash.core.statemachine

import jakarta.persistence.EntityManager
import java.time.Clock

/** The services a machine needs; the registry gives them to every machine at startup. */
class StateMachineRuntime(
    val clock: Clock,
    val entityManager: EntityManager,
    val timers: StateTimers?,
    val log: TransitionLog?,
    val metrics: StateMetrics,
)

package ru.spliterash.core.annotations

/**
 * Options of a state machine, read from the class of the machine (at run time and by the build). Without the annotation a
 * machine is [StateLock.VERSION] and keeps no log.
 *
 * @property lock how transitions of one entity are serialized.
 * @property log whether every executed transition is written to `state_transition_log` and the entity gets a `transitions` connection.
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.CLASS)
public annotation class StateMachineOptions(val lock: StateLock = StateLock.VERSION, val log: Boolean = false)

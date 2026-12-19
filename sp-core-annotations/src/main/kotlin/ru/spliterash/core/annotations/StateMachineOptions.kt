package ru.spliterash.core.annotations

/** How the transitions of one entity are serialized. */
public enum class StateLock {
    /** The `@Version` of the entity: a parallel transition fails with a version conflict and is repeated by its caller. */
    VERSION,

    /** The row is locked `FOR UPDATE` before the guards are checked: the second event waits and sees the new state. */
    PESSIMISTIC_WRITE,
}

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

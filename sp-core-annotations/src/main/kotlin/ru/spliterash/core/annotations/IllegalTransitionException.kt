package ru.spliterash.core.annotations

/**
 * A state machine refused the event.
 *
 * @property event the event
 * @property from the state the entity was in
 * @property failedGuards names of the guards that said no
 */
public class IllegalTransitionException(
    public val event: String,
    public val from: String,
    public val failedGuards: List<String> = emptyList(),
) : CommonErrorException("Event $event is not allowed in state $from")

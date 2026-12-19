package ru.spliterash.core.annotations

/**
 * Marks a function as a custom operation (action) of the API.
 * 
 * @property name GraphQL operation name; empty means the function name is used.
 * @property transactional `false` runs a global action without the mutation transaction (no transaction is open when it is called): for
 * operations that call a slow external service and open their own short transactions around it. Only a global action may be non-transactional.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.FUNCTION)
public annotation class Action(
    /** GraphQL operation name; empty means the function name is used. */
    val name: String = "",
    /** `false`: the runtime opens no transaction around the action (see above). */
    val transactional: Boolean = true,
)

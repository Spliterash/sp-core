package ru.spliterash.core.annotations

/**
 * Marks a function as a custom operation (action) of the API.
 * 
 * @property name GraphQL operation name; empty means the function name is used.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.FUNCTION)
public annotation class Action(
    /** GraphQL operation name; empty means the function name is used. */
    val name: String = "",
)

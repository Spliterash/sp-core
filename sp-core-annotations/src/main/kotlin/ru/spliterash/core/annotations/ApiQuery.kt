package ru.spliterash.core.annotations

/**
 * Declares the permission `<Type>.queries.<name>` of a root query about [entity]. The handler is written by hand (`@QueryMapping`).
 *
 * On a handler function the permission is checked before the function runs, and [name] defaults to the function name.
 * On a class it is only declared, for a handler that asks for it itself (a wider right for some arguments, for example).
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Repeatable
public annotation class ApiQuery(
    /** The entity the query returns. */
    val entity: kotlin.reflect.KClass<*>,
    /** The name of the query permission / root field; optional on a function (defaults to the function name). */
    val name: String = "",
)

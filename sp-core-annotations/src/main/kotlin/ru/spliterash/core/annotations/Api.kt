package ru.spliterash.core.annotations

/**
 * Marks a type as part of the generated GraphQL API.
 * 
 * @property name GraphQL type name; empty means the name is derived from the class.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS)
public annotation class Api(
    /** GraphQL type name; empty means the name is derived from the class. */
    val name: String = "",
)

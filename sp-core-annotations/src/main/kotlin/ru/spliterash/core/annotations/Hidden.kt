package ru.spliterash.core.annotations

/**
 * Excludes a declaration from the generated GraphQL API.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.PROPERTY, AnnotationTarget.FUNCTION)
public annotation class Hidden

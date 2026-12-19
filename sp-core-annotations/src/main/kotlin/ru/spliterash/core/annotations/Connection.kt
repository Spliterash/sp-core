package ru.spliterash.core.annotations

/**
 * Exposes a to-many relation as a paginated GraphQL connection.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.PROPERTY, AnnotationTarget.FUNCTION)
public annotation class Connection

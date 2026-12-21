package ru.spliterash.core.annotations

/**
 * Replaces the name a class or property has in the API; used for enum-like discriminators such as `@oneOf` keys.
 *
 * @property value the name in the API
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.PROPERTY)
public annotation class ApiName(val value: String)

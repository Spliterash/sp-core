package ru.spliterash.core.annotations

/**
 * Marks a property as a reference to another entity.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.PROPERTY, AnnotationTarget.FIELD)
public annotation class EntityReference

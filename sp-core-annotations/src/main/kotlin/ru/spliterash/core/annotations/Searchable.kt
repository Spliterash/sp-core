package ru.spliterash.core.annotations

/**
 * Marks a property as included in full-text style search.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.PROPERTY, AnnotationTarget.FIELD)
public annotation class Searchable

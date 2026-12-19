package ru.spliterash.core.annotations

/**
 * Marks a declaration as readable or callable only when a permission grants it.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.PROPERTY, AnnotationTarget.FUNCTION)
public annotation class Restricted

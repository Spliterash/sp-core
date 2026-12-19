package ru.spliterash.core.annotations

/** Marks a persistent property as editable through the generated create and update input. */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.PROPERTY)
public annotation class Input

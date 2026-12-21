package ru.spliterash.core.annotations

/**
 * A variant of an [ApiPolymorphic] interface.
 *
 * @property value the key of the variant in the `@oneOf` input; it is unique within the interface
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.CLASS)
public annotation class ApiVariant(val value: String)

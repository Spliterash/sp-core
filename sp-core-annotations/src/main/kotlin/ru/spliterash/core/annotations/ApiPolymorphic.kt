package ru.spliterash.core.annotations

/**
 * Marks an interface as a polymorphic API type (`@oneOf` input, union output) like a sealed hierarchy does, but without the rule that
 * the subtypes share its package: every class of the module annotated with [ApiVariant] that implements it is a variant.
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.CLASS)
public annotation class ApiPolymorphic

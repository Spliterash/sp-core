package ru.spliterash.core.annotations

/**
 * Marks an entity property as private: the field is returned only to a role that has `fields.<name>.read` for it, and is
 * accepted in an input only with `fields.<name>.write`. The field is nullable in the schema, so a refusal returns `null`.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.PROPERTY)
public annotation class Restricted

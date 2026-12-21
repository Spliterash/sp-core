package ru.spliterash.core.annotations

/**
 * Declares a constraint of the database that is created by static SQL (partial unique index, `EXCLUDE`), so that a violation
 * can be reported as a field error.
 *
 * For a single-field constraint, place `@DbConstraint("constraint_name")` directly on the property (leaving [fields] empty).
 * For a multi-field constraint, place it on the entity class and list the covered [fields].
 *
 * @property name constraint or index name in the database
 * @property fields entity properties the constraint covers (class-level only; leave empty on a property)
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.PROPERTY)
@Repeatable
public annotation class DbConstraint(val name: String, val fields: Array<String> = [])

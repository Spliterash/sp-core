package ru.spliterash.core.annotations

/**
 * On a to-one property of a child entity: the parent gets a paginated connection [name] of its children and `Query` gets a
 * copy that takes the parent id. On a function of `Connections<Parent>`: a connection with its own loading.
 *
 * @property name field name on the parent.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.PROPERTY, AnnotationTarget.FUNCTION)
public annotation class Connection(val name: String)

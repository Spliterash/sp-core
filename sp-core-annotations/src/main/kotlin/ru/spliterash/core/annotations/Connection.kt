package ru.spliterash.core.annotations

/**
 * On a to-one property of a child entity: the parent gets a paginated connection [name] of its children and `Query` gets a
 * copy that takes the parent id. On a function of `Connections<Parent>`: a connection with its own loading.
 *
 * By default, reading a connection requires only access to the parent and `Child.read`. Set [restricted] to `true` to
 * also gate the connection behind an explicit `Parent.relations.<name>` grant in the role files.
 *
 * @property name field name on the parent.
 * @property restricted when `true`, generates and requires an explicit `Parent.relations.<name>` permission.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.PROPERTY, AnnotationTarget.FUNCTION)
public annotation class Connection(
    val name: String,
    val restricted: Boolean = false,
)

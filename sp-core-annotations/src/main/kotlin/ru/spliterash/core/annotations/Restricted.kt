package ru.spliterash.core.annotations

/**
 * Marks an entity property as restricted: reading and/or writing it requires explicit field grants.
 *
 * @property value which operations require a field grant (`READ_WRITE` by default; `WRITE` leaves the field readable to anyone who can read the entity).
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.PROPERTY)
public annotation class Restricted(
    val value: Restrict = Restrict.READ_WRITE,
)

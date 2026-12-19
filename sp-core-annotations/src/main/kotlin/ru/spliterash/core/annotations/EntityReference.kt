package ru.spliterash.core.annotations

import kotlin.reflect.KClass

/**
 * Marks an id inside a JSON value as a reference to another entity: checked when the owner is written, blocks the delete of
 * the target and is listed by `whereUsed`.
 *
 * @property target the referenced entity
 * @property acyclic reject a write that makes the references of one entity type form a cycle
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.PROPERTY, AnnotationTarget.FIELD, AnnotationTarget.VALUE_PARAMETER)
public annotation class EntityReference(val target: KClass<*>, val acyclic: Boolean = false)

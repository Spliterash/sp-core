package ru.spliterash.core.annotations

import kotlin.reflect.KClass

/**
 * Adds virtual (non-persistent) fields of a Kotlin `data class` to the generated GraphQL input of [entity]'s mutations
 * (for example a checkbox that starts a business process on update, or a `reason` required on delete).
 *
 * Non-null properties without a default value are required in GraphQL; nullable properties or properties with a default
 * value are optional. A property annotated with `@Restricted` (or `@Restricted(Restrict.WRITE)`) requires
 * `fields.<name>.write` whenever the client sends it.
 *
 * @property entity the `@Api` entity whose mutation input receives these fields.
 * @property mutations the CRUD mutations (`CREATE`, `UPDATE`, `DELETE`) whose input receives these fields.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS)
public annotation class ApiExtra(
    val entity: KClass<*>,
    val mutations: Array<ApiMutation>,
)

package ru.spliterash.core.annotations

import kotlin.reflect.KClass

/**
 * Marks an entity as a meta property of [holder]: an optional typed extension that the holder has at most once. The holder gets
 * the field `<name>Meta` (the class name without the holder's name) and `metas`.
 *
 * @property holder the `@Api` entity the meta belongs to.
 * @property mutations generate `attach<Meta>`, `update<Meta>` and `detach<Meta>`; the holder needs `ApiMutation.UPDATE`.
 * @property restricted the meta is returned only to a role that has `fields.<name>Meta.read` on the holder.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS)
public annotation class Meta(
    val holder: KClass<*>,
    val mutations: Boolean = false,
    val restricted: Boolean = false,
)

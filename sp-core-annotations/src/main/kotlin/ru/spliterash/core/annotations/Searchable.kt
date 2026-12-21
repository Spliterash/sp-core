package ru.spliterash.core.annotations

/**
 * Marks a `String` property of an `@Api` entity as searchable by trigram similarity in the global `search` query.
 *
 * The first `@Searchable` property in declaration order is used as `SearchHit.title`, unless one property sets
 * [title] to `true`.
 *
 * @property title when `true`, this property is used as `SearchHit.title` regardless of declaration order.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.PROPERTY)
public annotation class Searchable(val title: Boolean = false)

package ru.spliterash.core.annotations

/**
 * Includes an entity in the global `search`.
 *
 * @property fields String properties searched by trigram similarity; the first one is the title of a hit.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS)
public annotation class Searchable(val fields: Array<String>)

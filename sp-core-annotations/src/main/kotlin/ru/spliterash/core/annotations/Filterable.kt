package ru.spliterash.core.annotations

/**
 * Lets clients filter by the elements of a list stored in a JSON column: `attributes: { has: { key: "map", value: "dust2" } }` selects
 * the entities whose list holds an element with these values. The property is a list of a data class of texts, numbers and booleans.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.PROPERTY)
public annotation class Filterable

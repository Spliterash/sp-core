package ru.spliterash.core.annotations

/**
 * Marks a class implementing `FilterOperation` (a Spring bean) as a custom filter operation: the build adds
 * `name: valueType` to the filter inputs of the given kinds (`StringFilter`, and `<Enum>Filter` for `ENUM`).
 *
 * @property name key in the filter input; it must equal `FilterOperation.name` of the bean
 * @property filters the filter inputs that get the operation
 * @property valueType GraphQL type of the value (`String`, `Int`, `[String!]` …)
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS)
public annotation class ApiFilterOperation(val name: String, val filters: Array<FilterKind>, val valueType: String)

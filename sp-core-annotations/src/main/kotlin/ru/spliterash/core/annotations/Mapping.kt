package ru.spliterash.core.annotations

import kotlin.reflect.KClass

/**
 * Replaces the name a class or property has in the API; used for enum-like discriminators such as `@oneOf` keys.
 *
 * @property value the name in the API
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.PROPERTY)
public annotation class ApiName(val value: String)

/**
 * On the root of a sealed hierarchy: every concrete subtype needs exactly one implementation of [handler]
 * (a generic interface with the subtype as its single type argument). The build fails otherwise and generates a dispatcher.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS)
public annotation class ExhaustiveHandler(
    /** The handler interface of the hierarchy. */
    val handler: KClass<*>,
)

/** The scalar filter inputs of the schema a custom filter operation can extend. */
public enum class FilterKind { ID, STRING, INT, LONG, FLOAT, BOOLEAN, INSTANT, DURATION, ENUM }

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

/**
 * Declares a constraint of the database that is created by static SQL (partial unique index, `EXCLUDE`), so that a violation
 * can be reported as a field error.
 *
 * @property name constraint or index name in the database
 * @property fields entity properties the constraint covers
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS)
@Repeatable
public annotation class DbConstraint(val name: String, val fields: Array<String>)

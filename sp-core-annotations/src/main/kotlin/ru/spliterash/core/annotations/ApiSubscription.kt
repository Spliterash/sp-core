package ru.spliterash.core.annotations

/**
 * Declares a root subscription that emits [entity]. The handler is written by hand (`@SubscriptionMapping`); the declaration
 * puts `<Type>.subscriptions.<name>` into the permission catalog, and the build maps the `Subscription` field called [name] to it.
 *
 * When placed on a handler function, [name] defaults to the function name if omitted.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Repeatable
public annotation class ApiSubscription(
    /** The entity the subscription emits. */
    val entity: kotlin.reflect.KClass<*>,
    /** The name of the root `Subscription` field; optional on a function (defaults to the function name). */
    val name: String = "",
)

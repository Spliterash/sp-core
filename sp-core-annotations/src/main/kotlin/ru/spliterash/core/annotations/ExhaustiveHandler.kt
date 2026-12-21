package ru.spliterash.core.annotations

import kotlin.reflect.KClass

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

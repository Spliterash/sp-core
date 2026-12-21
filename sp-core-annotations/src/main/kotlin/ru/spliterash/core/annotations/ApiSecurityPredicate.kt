package ru.spliterash.core.annotations

import kotlin.reflect.KClass

/**
 * Registers a custom named security predicate for [entity] that can be referenced in role policy files (`roles/`),
 * for example `active`, `lootbox.active`, or `active and account.id == $currentAccountId`.
 *
 * The annotated Spring `@Component` must implement `ru.spliterash.core.security.policy.SecurityPredicate<E>`.
 *
 * @property entity the `@Api` entity this predicate evaluates.
 * @property name the identifier used in role condition expressions.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS)
public annotation class ApiSecurityPredicate(
    val entity: KClass<*>,
    val name: String,
)

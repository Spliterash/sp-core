package ru.spliterash.core.annotations

/**
 * A permission of the application catalog. Application code never builds one from a string: the KSP processor generates a
 * constant for every permission (`AccountPermissions.Update`, `AccountPermissions.Fields.Mail.Read`).
 */
public sealed class Permission(
    /** The catalog key: `Account.update`, `Account.fields.mail.read`, `global.reindex`. */
    public val key: String,
) {
    /** The catalog key. */
    override fun toString(): String = key

    /** Permissions are equal when their keys are. */
    override fun equals(other: Any?): Boolean = other is Permission && other.key == key

    /** The hash of the key. */
    override fun hashCode(): Int = key.hashCode()
}

/**
 * A permission on an entity of type [T]. [T] is invariant, so a permission of `Account` cannot be checked against an `AccountBan`:
 * `access.check(AccountPermissions.Update, ban)` does not compile.
 */
public class EntityPermission<T : Any>(
    /** GraphQL type name of the entity. */
    public val type: String,
    /** The operation below the type: `read`, `update`, `relations.settings`, `fields.mail.read`. */
    public val operation: String,
) : Permission("$type.$operation")

/** A permission that belongs to no entity: a function of a `GlobalActions` bean. */
public class GlobalPermission(
    /** Name of the global action. */
    public val name: String,
) : Permission("global.$name")

/**
 * Declares a named root query that returns [entity]. The handler is written by hand (`@QueryMapping`); the declaration puts
 * `<Type>.queries.<name>` into the permission catalog and generates the constant to check in the handler.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Repeatable
public annotation class ApiQuery(
    /** The entity the query returns. */
    val entity: kotlin.reflect.KClass<*>,
    /** The name of the root query field. */
    val name: String,
)

/**
 * Declares a root subscription that emits [entity]. The handler is written by hand (`@SubscriptionMapping`); the declaration
 * puts `<Type>.subscriptions.<name>` into the permission catalog, and the build maps the `Subscription` field called [name] to it.
 */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Repeatable
public annotation class ApiSubscription(
    /** The entity the subscription emits. */
    val entity: kotlin.reflect.KClass<*>,
    /** The name of the root `Subscription` field. */
    val name: String,
)

/**
 * Lists the permissions a module generated. The generated catalog component of every entity and every `GlobalActions` bean
 * implements it, so the runtime knows the catalog without scanning anything.
 */
public interface PermissionCatalogSource {
    /** The permissions this source contributes. */
    public val permissions: List<Permission>
}

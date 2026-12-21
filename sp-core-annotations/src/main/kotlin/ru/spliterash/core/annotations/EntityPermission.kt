package ru.spliterash.core.annotations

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

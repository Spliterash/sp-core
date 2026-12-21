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

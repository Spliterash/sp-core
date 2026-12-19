package ru.spliterash.core.security.policy

/**
 * Extension point of the API layer for permissions. `sp-core-security` supplies the real implementation (roles, grants,
 * conditions); [AllowAll] is the default, and tests replace it with a configurable one.
 *
 * Every read path of the API asks it, never a role name: `entity` is the GraphQL type name (`Product`).
 */
public interface AccessPolicy {
    /** How the caller may read an entity type. */
    public fun read(entity: String): Access

    /** Whether the caller may create, update or delete (`operation`: `create`, `update`, `delete`) a record; [record] is checked by conditional grants. */
    public fun allows(entity: String, operation: String, record: Any? = null): Boolean

    /** Whether the caller may run the action (`Account.zeroing`, or just the name of a global action). */
    public fun allowsAction(action: String, record: Any? = null): Boolean

    /** How the caller may read a field marked as private; fields that are not private are visible together with the record. */
    public fun field(entity: String, field: String): Access

    /** The outcome of a read check. */
    public sealed interface Access {
        /** Every record is readable. */
        public data object Unconditional : Access

        /** [check] decides per record. */
        public class Conditional(public val check: (Any) -> Boolean) : Access

        /** Nothing is readable. */
        public data object None : Access
    }
}

/** The caller may do everything. */
public object AllowAll : AccessPolicy {
    override fun read(entity: String): AccessPolicy.Access = AccessPolicy.Access.Unconditional
    override fun allows(entity: String, operation: String, record: Any?): Boolean = true
    override fun allowsAction(action: String, record: Any?): Boolean = true
    override fun field(entity: String, field: String): AccessPolicy.Access = AccessPolicy.Access.Unconditional
}

package ru.spliterash.core.annotations

/**
 * Lists the permissions a module generated. The generated catalog component of every entity and every `GlobalActions` bean
 * implements it, so the runtime knows the catalog without scanning anything.
 */
public interface PermissionCatalogSource {
    /** The permissions this source contributes. */
    public val permissions: List<Permission>
}

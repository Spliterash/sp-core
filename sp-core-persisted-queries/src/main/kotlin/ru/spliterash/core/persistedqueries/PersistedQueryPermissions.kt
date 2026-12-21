package ru.spliterash.core.persistedqueries

import ru.spliterash.core.annotations.GlobalPermission

/** The three global permissions of the module. */
object PersistedQueryPermissions {
    val CustomQuery = GlobalPermission("customQuery")
    val Upload = GlobalPermission("uploadPersistedQueries")
    val Reload = GlobalPermission("reloadPersistedQueries")
}

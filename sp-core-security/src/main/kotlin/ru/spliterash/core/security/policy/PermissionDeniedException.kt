package ru.spliterash.core.security.policy

import org.springframework.security.access.AccessDeniedException
import ru.spliterash.core.annotations.Permission

/**
 * A refusal. [permission] is the catalog key the client sees in `extensions.permission`; [anonymous] decides between
 * `UNAUTHORIZED` (no caller) and `FORBIDDEN`. [reason], when given, is shown to the client: it says how to ask for less.
 */
class PermissionDeniedException(val permission: Permission, val anonymous: Boolean, val reason: String? = null) :
    AccessDeniedException(reason ?: "${permission.key} is not allowed")

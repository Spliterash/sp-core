package ru.spliterash.core.security.policy

import org.springframework.security.access.AccessDeniedException
import ru.spliterash.core.annotations.Permission

/**
 * A refusal. [permission] is the catalog key the client sees in `extensions.permission`; [anonymous] decides between
 * `UNAUTHORIZED` (no caller) and `FORBIDDEN`.
 */
class PermissionDeniedException(val permission: Permission, val anonymous: Boolean) : AccessDeniedException("${permission.key} is not allowed")

package ru.spliterash.core.graphql

/** One permission of ‵me.permissions‵; [conditional] is true when a condition limits it. */
class GrantedPermission(val key: String, val conditional: Boolean)

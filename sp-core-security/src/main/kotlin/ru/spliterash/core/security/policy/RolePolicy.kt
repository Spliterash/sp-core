package ru.spliterash.core.security.policy

/** One role of the compiled policy. */
data class RolePolicy(val name: String, val extends: List<String>, val grants: Map<String, Grant>)

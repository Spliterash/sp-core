package ru.spliterash.core.security.policy

data class IsNull(val path: PathOperand, val negated: Boolean) : Node

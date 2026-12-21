package ru.spliterash.core.security.policy

data class In(val path: PathOperand, val values: List<LiteralOperand>) : Node

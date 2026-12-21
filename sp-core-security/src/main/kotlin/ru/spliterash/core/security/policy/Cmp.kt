package ru.spliterash.core.security.policy

data class Cmp(val op: CmpOp, val left: Operand, val right: Operand) : Node

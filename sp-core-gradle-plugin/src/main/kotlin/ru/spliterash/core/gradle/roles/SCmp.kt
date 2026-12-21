package ru.spliterash.core.gradle.roles

internal data class SCmp(val op: String, val left: SOperand, val right: SOperand, override val at: Int) : Syn

package ru.spliterash.core.gradle.roles

internal data class SPath(val segments: List<SSeg>, override val at: Int) : SOperand

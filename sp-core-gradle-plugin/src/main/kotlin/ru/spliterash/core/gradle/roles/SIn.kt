package ru.spliterash.core.gradle.roles

internal data class SIn(val path: SPath, val values: List<SLit>, override val at: Int) : Syn

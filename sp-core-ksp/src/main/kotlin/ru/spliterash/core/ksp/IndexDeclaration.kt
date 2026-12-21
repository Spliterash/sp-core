package ru.spliterash.core.ksp

/** One element of the module index. [owner] is the enclosing class, or the package for top-level elements. */
data class IndexDeclaration(val kind: String, val annotation: String, val owner: String, val name: String)

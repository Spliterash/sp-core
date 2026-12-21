package ru.spliterash.core.ksp

/** Fails the compilation of the module with a message that names the offending declaration. */
class ApiModelException(message: String) : RuntimeException(message)

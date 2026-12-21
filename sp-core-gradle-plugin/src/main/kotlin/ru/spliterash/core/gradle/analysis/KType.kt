package ru.spliterash.core.gradle.analysis

/** A Kotlin type from the metadata of a class: the class name with dots (`a.Outer.Inner`), nullability and type arguments. */
internal class KType(val className: String, val nullable: Boolean, val arguments: List<KType>)

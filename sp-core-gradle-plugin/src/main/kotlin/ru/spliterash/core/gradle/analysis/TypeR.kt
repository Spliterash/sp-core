package ru.spliterash.core.gradle.analysis

/** A type reference of the API model: [kind] is the name of the KSP kind (STRING, ENTITY, OBJECT …). */
internal class TypeR(val kind: String, val name: String, val list: Boolean, val nullable: Boolean)

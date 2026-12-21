package ru.spliterash.core.gradle.roles

internal data class VT(val kind: String, val enumName: String? = null) {
    val numeric get() = kind == "INT" || kind == "LONG" || kind == "DOUBLE"
    override fun toString() = if (kind == "ENUM") "enum ${enumName}" else kind.lowercase()
}

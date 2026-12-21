package ru.spliterash.core.gradle.analysis

/**
 * A method identified by owner, name and descriptor. [key] is the JVM signature used in the manifest.
 * [receiver] is the class of `this` when it is known to be exactly one: an inherited method then calls only the overrides of that class.
 */
internal data class MethodRef(val owner: String, val name: String, val desc: String, val receiver: String? = null) {
    val key: String get() = "$owner.$name$desc"
}

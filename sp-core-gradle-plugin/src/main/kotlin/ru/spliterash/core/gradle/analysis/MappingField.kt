package ru.spliterash.core.gradle.analysis

/** A field of the schema that a handwritten Spring for GraphQL mapping method declares through its Kotlin signature. */
internal class MappingField(val parent: String, val name: String, val arguments: List<Pair<String, String>>, val type: String, val method: String) {
    val sdl: String get() = name + (if (arguments.isEmpty()) "" else arguments.joinToString(", ", "(", ")") { "${it.first}: ${it.second}" }) + ": " + type
}

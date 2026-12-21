package ru.spliterash.core.gradle.analysis

internal class ActionM(val name: String, val owner: String, val function: String, val entity: String?, val params: List<Pair<String, TypeR>>, val result: TypeR?, val field: String? = null) {
    /** The only parameter `input` when it is a non-null object: it is the argument itself (a global action) or is flattened into the input of the entity action. */
    val directInput: TypeR? get() = params.singleOrNull()?.takeIf { it.first == "input" && it.second.kind == "OBJECT" && !it.second.list && !it.second.nullable }?.second
}

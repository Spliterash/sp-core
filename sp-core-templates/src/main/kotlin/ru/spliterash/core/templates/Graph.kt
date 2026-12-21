package ru.spliterash.core.templates

/** The desired graph in creation order: a node comes after the nodes it refers to. */
class Graph(val nodes: List<Node>) {
    private val byKey = nodes.associateBy { it.key }

    operator fun get(key: String): Node? = byKey[key]
}

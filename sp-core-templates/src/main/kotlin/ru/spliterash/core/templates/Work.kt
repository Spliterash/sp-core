package ru.spliterash.core.templates

/** What apply needs of a node besides what the caller sees. */
internal class Work(val node: Node?, val entity: Any?, val occupant: Any?, val metas: Map<Class<*>, Any>, val occupantDiffers: List<String> = emptyList())

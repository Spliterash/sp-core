package ru.spliterash.core.gradle.roles

import ru.spliterash.core.gradle.analysis.EntityM

/** The metamodel conditions are checked against: the entities, enums and custom security predicates of the KSP indexes. */
internal class Metamodel(
    val entities: Map<String, EntityM>,
    val enums: Map<String, List<String>>,
    val predicates: Map<String, Set<String>> = emptyMap(),
)

package ru.spliterash.core.graphql.api

/** The operations generated from the `@Action` functions of one class. */
interface ActionProvider {
    val operations: List<ActionOperation>
}

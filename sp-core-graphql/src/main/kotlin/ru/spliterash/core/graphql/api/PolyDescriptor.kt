package ru.spliterash.core.graphql.api

/** The generated description of the root of a sealed JSON hierarchy: which GraphQL type a stored value is. */
abstract class PolyDescriptor<T : Any>(val root: Class<T>, val name: String, val subtypes: Map<Class<out T>, String>)

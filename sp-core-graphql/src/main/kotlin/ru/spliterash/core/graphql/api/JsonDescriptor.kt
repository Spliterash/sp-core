package ru.spliterash.core.graphql.api

/** The generated description of a data class (or of one subtype of a sealed class) stored in a JSON column. */
abstract class JsonDescriptor<T : Any>(val type: Class<T>, val name: String, val fields: List<ApiField<T>>)

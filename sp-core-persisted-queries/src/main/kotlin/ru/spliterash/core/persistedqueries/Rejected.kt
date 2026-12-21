package ru.spliterash.core.persistedqueries

import graphql.ErrorClassification
import graphql.GraphQLError
import graphql.language.SourceLocation

/** The error of a rejected query; written by hand because graphql-java's self-typed error builder overflows the Kotlin compiler. */
internal class Rejected(private val kind: PersistedQueryError, private val text: String) : GraphQLError {
    override fun getMessage(): String = text
    override fun getLocations(): List<SourceLocation>? = null
    override fun getErrorType(): ErrorClassification = kind
}

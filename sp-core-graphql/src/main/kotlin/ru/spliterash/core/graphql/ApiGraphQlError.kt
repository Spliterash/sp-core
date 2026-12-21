package ru.spliterash.core.graphql

import graphql.GraphQLError

/** A plain error; graphql-java's builder is self-typed, which the Kotlin compiler cannot resolve. */
internal class ApiGraphQlError(
    private val text: String,
    private val classification: graphql.ErrorClassification,
    private val location: graphql.language.SourceLocation?,
    private val errorPath: List<Any>,
    private val extra: Map<String, Any>? = null,
) : GraphQLError {
    override fun getMessage(): String = text
    override fun getLocations(): List<graphql.language.SourceLocation>? = listOfNotNull(location)
    override fun getErrorType(): graphql.ErrorClassification = classification
    override fun getPath(): List<Any> = errorPath
    override fun getExtensions(): Map<String, Any>? = extra
}

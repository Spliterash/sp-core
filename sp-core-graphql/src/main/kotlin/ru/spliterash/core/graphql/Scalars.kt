package ru.spliterash.core.graphql

import graphql.GraphQLContext
import graphql.execution.CoercedVariables
import graphql.language.StringValue
import graphql.language.Value
import graphql.schema.Coercing
import graphql.schema.CoercingParseLiteralException
import graphql.schema.CoercingParseValueException
import graphql.schema.CoercingSerializeException
import graphql.schema.GraphQLScalarType
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.Locale

/** The `Instant` and `Duration` scalars of the API: ISO-8601 strings, moments always printed in UTC. */
object Scalars {
    val INSTANT: GraphQLScalarType = scalar("Instant", "Moment in ISO-8601, for example 2026-12-19T10:00:00Z. An offset on input is converted to UTC.", Instant::class.java, Instant::parse)
    val DURATION: GraphQLScalarType = scalar("Duration", "Duration in ISO-8601, for example PT5M.", Duration::class.java, Duration::parse)

    private fun <T : Any> scalar(name: String, description: String, type: Class<T>, parse: (String) -> T): GraphQLScalarType =
        GraphQLScalarType.newScalar().name(name).description(description).coercing(object : Coercing<T, String> {
            override fun serialize(dataFetcherResult: Any, graphQLContext: GraphQLContext, locale: Locale): String =
                if (type.isInstance(dataFetcherResult)) dataFetcherResult.toString() else throw CoercingSerializeException("Expected a ${type.simpleName}, got ${dataFetcherResult::class.simpleName}")

            override fun parseValue(input: Any, graphQLContext: GraphQLContext, locale: Locale): T =
                (input as? String)?.let { text -> read(text) { CoercingParseValueException(it) } } ?: throw CoercingParseValueException("$name must be an ISO-8601 string")

            override fun parseLiteral(input: Value<*>, variables: CoercedVariables, graphQLContext: GraphQLContext, locale: Locale): T =
                (input as? StringValue)?.let { read(it.value!!) { message -> CoercingParseLiteralException(message) } } ?: throw CoercingParseLiteralException("$name must be an ISO-8601 string")

            private fun read(text: String, error: (String) -> RuntimeException): T =
                try {
                    parse(text)
                } catch (_: DateTimeParseException) {
                    throw error("Not an ISO-8601 $name: '$text'")
                }
        }).build()
}

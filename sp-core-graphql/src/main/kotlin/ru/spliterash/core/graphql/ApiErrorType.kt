package ru.spliterash.core.graphql

import graphql.ErrorClassification

/** Errors of the API that are not a member of an operation's union: they are ordinary GraphQL errors. */
enum class ApiErrorType : ErrorClassification {
    INVALID_CURSOR,
    QUERY_TOO_COMPLEX,
    SUBSCRIPTION_LAGGED,
}

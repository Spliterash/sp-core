package ru.spliterash.core.persistedqueries

import graphql.ErrorClassification

/** The classifications of the errors of a rejected persisted query. */
enum class PersistedQueryError : ErrorClassification {
    PERSISTED_QUERY_NOT_FOUND,
    PERSISTED_QUERY_HASH_MISMATCH,
    ONLY_PERSISTED_QUERY_ALLOWED,
}

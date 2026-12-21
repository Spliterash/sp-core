package ru.spliterash.core.graphql

/** An error value in the response: the fields of the GraphQL error type, found by name like the properties of a map. */
class ApiErrorValue(val typeName: String, fields: Map<String, Any?>) : Map<String, Any?> by fields {
    companion object {
        /** The key in the GraphQL context under which the last error returned as a union member is left, for the executor of scheduled operations. */
        const val LAST_ERROR_KEY = "spcore.lastError"
    }
}

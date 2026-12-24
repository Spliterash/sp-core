package ru.spliterash.core.graphql

import graphql.GraphQLError
import graphql.schema.DataFetchingEnvironment
import org.springframework.graphql.execution.DataFetcherExceptionResolverAdapter
import org.springframework.graphql.execution.ErrorType
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.AuthenticationException
import ru.spliterash.core.security.policy.PermissionDeniedException

/** Maps the exceptions that are not part of a result union to the GraphQL errors the API promises. */
class ApiExceptionResolver : DataFetcherExceptionResolverAdapter() {
    override fun resolveToSingleError(ex: Throwable, env: DataFetchingEnvironment): GraphQLError? {
        if (ex is PermissionDeniedException) {
            return error(env, if (ex.anonymous) ErrorType.UNAUTHORIZED else ErrorType.FORBIDDEN, ex.reason ?: if (ex.anonymous) "Unauthorized" else "Forbidden", mapOf("permission" to ex.permission.key))
        }
        if (ex is AccessDeniedException) return error(env, ErrorType.FORBIDDEN, "Forbidden")
        if (ex is AuthenticationException) return error(env, ErrorType.UNAUTHORIZED, "Unauthorized")
        if (ex is BadRequestException) return error(env, ErrorType.BAD_REQUEST, ex.message)
        if (ex is InvalidCursorException) return error(env, ApiErrorType.INVALID_CURSOR, ex.message)
        if (ex is QueryTooComplexException) return error(env, ApiErrorType.QUERY_TOO_COMPLEX, ex.message)
        return null
    }

    private fun error(env: DataFetchingEnvironment, type: graphql.ErrorClassification, message: String?, extra: Map<String, Any>? = null): GraphQLError =
        ApiGraphQlError(message ?: type.toString(), type, env.field.sourceLocation, env.executionStepInfo.path.toList(), extra)
}

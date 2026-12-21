package ru.spliterash.core.graphql

import graphql.execution.AbortExecutionException
import graphql.ExecutionResult
import graphql.execution.instrumentation.InstrumentationContext
import graphql.execution.instrumentation.InstrumentationState
import graphql.execution.instrumentation.SimplePerformantInstrumentation
import graphql.execution.instrumentation.parameters.InstrumentationExecuteOperationParameters
import graphql.language.Field
import graphql.language.FragmentSpread
import graphql.language.InlineFragment
import graphql.language.IntValue
import graphql.language.Selection
import graphql.language.SelectionSet
import graphql.language.VariableReference
import graphql.schema.GraphQLFieldsContainer
import graphql.schema.GraphQLTypeUtil
import org.springframework.graphql.execution.ErrorType

/**
 * Rejects a query that is too deep or too expensive before any data fetcher runs, and introspection when the request asks for
 * it to be off. The cost of a field is 1; the cost of a connection is its page size times the cost of what is selected in it.
 */
class ApiLimitsInstrumentation(private val properties: ApiProperties) : SimplePerformantInstrumentation() {
    override fun beginExecuteOperation(parameters: InstrumentationExecuteOperationParameters, state: InstrumentationState?): InstrumentationContext<ExecutionResult>? {
        val context = parameters.executionContext
        val schema = context.graphQLSchema
        val root = context.operationDefinition.selectionSet
        val rootType = when (context.operationDefinition.operation) {
            graphql.language.OperationDefinition.Operation.MUTATION -> schema.mutationType
            graphql.language.OperationDefinition.Operation.SUBSCRIPTION -> schema.subscriptionType
            else -> schema.queryType
        }
        val introspectionOff = context.graphQLContext.get<Any>(NO_INTROSPECTION) == true
        val fragments = context.fragmentsByName
        val variables = context.coercedVariables

        fun pageSize(field: Field): Long {
            for (name in listOf("first", "limit", "last")) {
                val value = field.arguments.firstOrNull { it.name == name }?.value ?: continue
                val number = when (value) {
                    is IntValue -> value.value.toLong()
                    is VariableReference -> (variables.get(value.name) as? Number)?.toLong()
                    else -> null
                }
                if (number != null) return number.coerceAtMost(properties.maxPageSize.toLong())
            }
            return properties.defaultPageSize.toLong()
        }

        // The depth is that of the deepest field; the cost is summed over the tree.
        // Introspection meta-fields (`__schema`, `__type`) read in-memory schema metadata and standard clients nest
        // `TypeRef.ofType` 7+ levels deep (total depth 13-15), so they are excluded from the business query limits
        // (and gated separately by NO_INTROSPECTION) while still bounded by MAX_INTROSPECTION_DEPTH.
        fun walk(selections: SelectionSet?, parent: GraphQLFieldsContainer?, depth: Int, seen: Set<String>, introspection: Boolean = false): Pair<Int, Long> {
            var deepest = depth
            var cost = 0L
            for (selection: Selection<*> in selections?.selections.orEmpty()) {
                when (selection) {
                    is Field -> {
                        if (selection.name == "__typename") continue
                        val isIntrospectionRoot = depth == 0 && (selection.name == "__schema" || selection.name == "__type")
                        if (isIntrospectionRoot) {
                            if (introspectionOff) throw AbortExecutionException(listOf(ApiGraphQlError("Introspection is disabled for this request", ErrorType.FORBIDDEN, null, emptyList())))
                            val (introDepth, _) = walk(selection.selectionSet, null, 1, seen, introspection = true)
                            if (introDepth > MAX_INTROSPECTION_DEPTH) throw tooComplex("depth", introDepth.toLong(), MAX_INTROSPECTION_DEPTH.toLong())
                            continue
                        }
                        val definition = parent?.getFieldDefinition(selection.name)
                        val child = definition?.let { GraphQLTypeUtil.unwrapAll(it.type) as? GraphQLFieldsContainer }
                        val (d, c) = walk(selection.selectionSet, child, depth + 1, seen, introspection)
                        val connection = !introspection && definition != null && (definition.getArgument("first") != null || definition.getArgument("limit") != null)
                        deepest = maxOf(deepest, d)
                        cost += 1 + if (connection) pageSize(selection) * c else c
                    }
                    is InlineFragment -> {
                        val type = selection.typeCondition?.name?.let { schema.getType(it) as? GraphQLFieldsContainer } ?: parent
                        val (d, c) = walk(selection.selectionSet, type, depth, seen, introspection)
                        deepest = maxOf(deepest, d)
                        cost += c
                    }
                    is FragmentSpread -> if (selection.name !in seen) {
                        val fragment = fragments[selection.name] ?: continue
                        val type = schema.getType(fragment.typeCondition.name!!) as? GraphQLFieldsContainer ?: parent
                        val (d, c) = walk(fragment.selectionSet, type, depth, seen + selection.name, introspection)
                        deepest = maxOf(deepest, d)
                        cost += c
                    }
                    else -> Unit
                }
            }
            // Capped, so that the products of nested pages cannot overflow into a small number.
            return deepest to cost.coerceAtMost(Int.MAX_VALUE.toLong())
        }

        val (depth, cost) = walk(root, rootType, 0, emptySet())
        if (depth > properties.maxDepth) throw tooComplex("depth", depth.toLong(), properties.maxDepth.toLong())
        if (cost > properties.maxComplexity) throw tooComplex("complexity", cost, properties.maxComplexity.toLong())
        return super.beginExecuteOperation(parameters, state)
    }

    private fun tooComplex(what: String, actual: Long, limit: Long) = AbortExecutionException(
        listOf(ApiGraphQlError("The query $what $actual is above the limit $limit", ApiErrorType.QUERY_TOO_COMPLEX, null, emptyList(), mapOf("actual" to actual, "limit" to limit))),
    )

    companion object {
        const val NO_INTROSPECTION = "spcore.noIntrospection"
        private const val MAX_INTROSPECTION_DEPTH = 25
    }
}

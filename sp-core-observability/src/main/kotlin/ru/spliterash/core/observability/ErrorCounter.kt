package ru.spliterash.core.observability

import graphql.ExecutionResult
import graphql.execution.instrumentation.InstrumentationState
import graphql.execution.instrumentation.SimplePerformantInstrumentation
import graphql.execution.instrumentation.parameters.InstrumentationExecutionParameters
import io.micrometer.core.instrument.MeterRegistry
import ru.spliterash.core.graphql.ApiErrorValue
import java.util.concurrent.CompletableFuture

/** `graphql.errors{operation,code}`: the error that an operation returned as a member of its result union. */
class ErrorCounter(private val registry: MeterRegistry, private val names: OperationNames) : SimplePerformantInstrumentation() {
    override fun instrumentExecutionResult(result: ExecutionResult, parameters: InstrumentationExecutionParameters, state: InstrumentationState?): CompletableFuture<ExecutionResult> {
        val error = parameters.executionInput.graphQLContext.get<Any>(ApiErrorValue.LAST_ERROR_KEY) as? ApiErrorValue
        if (error != null) registry.counter("graphql.errors", "operation", names.of(parameters.executionInput.operationName), "code", error["code"]?.toString() ?: error.typeName).increment()
        return super.instrumentExecutionResult(result, parameters, state)
    }
}

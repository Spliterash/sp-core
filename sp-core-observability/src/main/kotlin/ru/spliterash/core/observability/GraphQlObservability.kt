package ru.spliterash.core.observability

import graphql.ExecutionResult
import graphql.execution.instrumentation.InstrumentationState
import graphql.execution.instrumentation.SimplePerformantInstrumentation
import graphql.execution.instrumentation.parameters.InstrumentationExecutionParameters
import io.micrometer.common.KeyValue
import io.micrometer.common.KeyValues
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.graphql.observation.DefaultExecutionRequestObservationConvention
import org.springframework.graphql.observation.ExecutionRequestObservationContext
import ru.spliterash.core.graphql.ApiErrorValue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap

/** The names of operations that become a tag: the first [limit] distinct ones; the others and the anonymous operations are `other`. */
class OperationNames(private val limit: Int) {
    private val known = ConcurrentHashMap.newKeySet<String>()

    fun of(name: String?): String = when {
        name.isNullOrBlank() -> OTHER
        name in known || (known.size < limit && known.add(name)) -> name
        else -> OTHER
    }

    companion object {
        const val OTHER = "other"
    }
}

/** `graphql.request` is tagged with the operation, its type and the outcome. */
class OperationConvention(private val names: OperationNames) : DefaultExecutionRequestObservationConvention() {
    override fun getLowCardinalityKeyValues(context: ExecutionRequestObservationContext): KeyValues =
        super.getLowCardinalityKeyValues(context).and(KeyValue.of("operation", names.of(context.executionInput.operationName)), KeyValue.of("type", operationType(context).value))
}

/** `graphql.errors{operation,code}`: the error that an operation returned as a member of its result union. */
class ErrorCounter(private val registry: MeterRegistry, private val names: OperationNames) : SimplePerformantInstrumentation() {
    override fun instrumentExecutionResult(result: ExecutionResult, parameters: InstrumentationExecutionParameters, state: InstrumentationState?): CompletableFuture<ExecutionResult> {
        val error = parameters.executionInput.graphQLContext.get<Any>(ApiErrorValue.LAST_ERROR_KEY) as? ApiErrorValue
        if (error != null) registry.counter("graphql.errors", "operation", names.of(parameters.executionInput.operationName), "code", error["code"]?.toString() ?: error.typeName).increment()
        return super.instrumentExecutionResult(result, parameters, state)
    }
}

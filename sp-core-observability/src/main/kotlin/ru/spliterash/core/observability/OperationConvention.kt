package ru.spliterash.core.observability

import io.micrometer.common.KeyValue
import io.micrometer.common.KeyValues
import org.springframework.graphql.observation.DefaultExecutionRequestObservationConvention
import org.springframework.graphql.observation.ExecutionRequestObservationContext

/** `graphql.request` is tagged with the operation, its type and the outcome. */
class OperationConvention(private val names: OperationNames) : DefaultExecutionRequestObservationConvention() {
    override fun getLowCardinalityKeyValues(context: ExecutionRequestObservationContext): KeyValues =
        super.getLowCardinalityKeyValues(context).and(KeyValue.of("operation", names.of(context.executionInput.operationName)), KeyValue.of("type", operationType(context).value))
}

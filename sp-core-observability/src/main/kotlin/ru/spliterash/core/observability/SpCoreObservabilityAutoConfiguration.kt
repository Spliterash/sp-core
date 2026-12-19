package ru.spliterash.core.observability

import io.micrometer.core.instrument.MeterRegistry
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.core.Ordered
import org.springframework.graphql.observation.ExecutionRequestObservationConvention

/** The metrics of GraphQL operations and the id of a request in the log. */
@AutoConfiguration
class SpCoreObservabilityAutoConfiguration {
    @Bean
    fun spCoreOperationNames(@Value("\${sp-core.observability.max-operation-names:200}") limit: Int) = OperationNames(limit)

    @Bean
    fun spCoreOperationConvention(names: OperationNames): ExecutionRequestObservationConvention = OperationConvention(names)

    @Bean
    fun spCoreErrorCounter(registry: MeterRegistry, names: OperationNames) = ErrorCounter(registry, names)

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnClass(name = ["jakarta.servlet.Filter"])
    fun spCoreRequestIdFilter() = FilterRegistrationBean(RequestIdFilter()).apply { order = Ordered.HIGHEST_PRECEDENCE }
}

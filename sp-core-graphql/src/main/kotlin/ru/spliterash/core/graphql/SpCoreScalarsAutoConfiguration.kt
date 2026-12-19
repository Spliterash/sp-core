package ru.spliterash.core.graphql

import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.graphql.execution.RuntimeWiringConfigurer

@AutoConfiguration
class SpCoreScalarsAutoConfiguration {
    @Bean
    fun spCoreScalars(): RuntimeWiringConfigurer = RuntimeWiringConfigurer { it.scalar(Scalars.INSTANT).scalar(Scalars.DURATION).scalar(Scalars.LONG) }
}

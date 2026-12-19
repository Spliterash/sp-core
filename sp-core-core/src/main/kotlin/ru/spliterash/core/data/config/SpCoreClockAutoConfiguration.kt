package ru.spliterash.core.data.config

import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.context.annotation.Bean
import java.time.Clock

/** One UTC clock for all time-dependent sp-core code; tests and applications replace it with their own bean. */
@AutoConfiguration
class SpCoreClockAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean(Clock::class)
    fun spCoreClock(): Clock = Clock.systemUTC()
}

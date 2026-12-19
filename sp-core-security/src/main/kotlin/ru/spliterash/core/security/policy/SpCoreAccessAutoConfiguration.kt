package ru.spliterash.core.security.policy

import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.context.annotation.Bean

/** Registers [AllowAll] until an application (or `sp-core-security` proper) defines its own [AccessPolicy]. */
@AutoConfiguration
public class SpCoreAccessAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean(AccessPolicy::class)
    public fun spCoreAccessPolicy(): AccessPolicy = AllowAll
}

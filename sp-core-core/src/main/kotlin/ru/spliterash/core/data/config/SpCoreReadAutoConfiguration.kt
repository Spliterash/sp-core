package ru.spliterash.core.data.config

import org.springframework.beans.factory.BeanFactory
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.core.env.Environment
import ru.spliterash.core.data.audit.AuditContextProvider
import ru.spliterash.core.data.read.NoopStickyPrimaryPolicy
import ru.spliterash.core.data.read.PrincipalWindowStickyPrimaryPolicy
import ru.spliterash.core.data.read.ReplicaDataSourcePostProcessor
import ru.spliterash.core.data.read.StickyPrimaryListener
import ru.spliterash.core.data.read.StickyPrimaryPolicy
import java.time.Clock

/** Read replica routing; every bean here is inert until `sp-core.datasource.replica.url` is set. */
@AutoConfiguration(after = [SpCoreDataAutoConfiguration::class])
class SpCoreReadAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean
    fun spCoreAuditContextProvider() = AuditContextProvider { null }

    @Bean
    @ConditionalOnMissingBean(StickyPrimaryPolicy::class)
    @ConditionalOnProperty("sp-core.datasource.replica.url")
    fun spCoreStickyPrimaryPolicy(properties: SpCoreProperties, clock: Clock, context: AuditContextProvider): StickyPrimaryPolicy =
        PrincipalWindowStickyPrimaryPolicy(properties.datasource.replica.stickyWindow, clock, context)

    @Bean
    @ConditionalOnMissingBean(StickyPrimaryPolicy::class)
    fun spCoreNoopStickyPrimaryPolicy(): StickyPrimaryPolicy = NoopStickyPrimaryPolicy

    @Bean
    fun spCoreStickyPrimaryListener(policy: StickyPrimaryPolicy) = StickyPrimaryListener(policy)

    companion object {
        /** Static: a post processor must be created before the beans it processes. */
        @JvmStatic
        @Bean
        @ConditionalOnProperty("sp-core.datasource.replica.url")
        fun spCoreReplicaDataSourcePostProcessor(environment: Environment, beanFactory: BeanFactory) =
            ReplicaDataSourcePostProcessor(environment, beanFactory)
    }
}

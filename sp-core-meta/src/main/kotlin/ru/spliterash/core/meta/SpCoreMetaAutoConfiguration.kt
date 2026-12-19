package ru.spliterash.core.meta

import jakarta.persistence.EntityManager
import jakarta.persistence.EntityManagerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration
import org.springframework.context.ApplicationEventPublisher
import org.springframework.context.annotation.Bean
import org.springframework.graphql.execution.BatchLoaderRegistry
import ru.spliterash.core.data.read.ReadTransactions
import ru.spliterash.core.graphql.ApiRegistry
import ru.spliterash.core.graphql.SpCoreApiAutoConfiguration
import ru.spliterash.core.security.policy.AccessPolicy

@AutoConfiguration(after = [HibernateJpaAutoConfiguration::class, SpCoreApiAutoConfiguration::class])
@ConditionalOnBean(EntityManagerFactory::class)
class SpCoreMetaAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean
    fun spCoreMetaService(entityManager: EntityManager, events: ApplicationEventPublisher) = MetaService(entityManager, events)

    @Bean
    @ConditionalOnBean(ApiRegistry::class)
    fun spCoreMetaWiring(registry: ApiRegistry, policy: AccessPolicy, loaders: BatchLoaderRegistry, reads: ReadTransactions, entityManager: EntityManager) =
        MetaWiring(registry, policy, loaders, reads, entityManager)
}

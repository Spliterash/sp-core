package ru.spliterash.core.persistedqueries.config

import jakarta.persistence.EntityManager
import jakarta.persistence.EntityManagerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.graphql.autoconfigure.GraphQlSourceBuilderCustomizer
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes
import org.springframework.transaction.PlatformTransactionManager
import tools.jackson.databind.json.JsonMapper
import ru.spliterash.core.data.concurrency.Upserts
import ru.spliterash.core.persistedqueries.DatabasePersistedQueryStore
import ru.spliterash.core.persistedqueries.FolderPersistedQueryStore
import ru.spliterash.core.persistedqueries.PersistedQueries
import ru.spliterash.core.persistedqueries.PersistedQuery
import ru.spliterash.core.persistedqueries.PersistedQueryPermissions
import ru.spliterash.core.persistedqueries.PersistedQueryProperties
import ru.spliterash.core.persistedqueries.PersistedQueryStore
import ru.spliterash.core.persistedqueries.ReloadPersistedQueriesMutation
import ru.spliterash.core.persistedqueries.SpCorePersistedQuerySupport
import ru.spliterash.core.persistedqueries.UploadPersistedQueriesMutation
import ru.spliterash.core.security.config.BuiltinPermissions
import ru.spliterash.core.security.policy.AccessPolicy
import java.nio.file.Path
import java.time.Clock
import java.time.Duration

/** Persisted queries; nothing but the permissions exists until `sp-core.persisted-queries.enabled` is set. */
@AutoConfiguration(after = [HibernateJpaAutoConfiguration::class])
@EnableConfigurationProperties(PersistedQueryProperties::class)
@ConditionalOnProperty("sp-core.persisted-queries.enabled")
class SpCorePersistedQueryAutoConfiguration {
    @Bean
    fun spCorePersistedQueryPermissions() = BuiltinPermissions(listOf(PersistedQueryPermissions.CustomQuery, PersistedQueryPermissions.Upload, PersistedQueryPermissions.Reload))

    @Bean
    fun spCorePersistedQueryStore(
        properties: PersistedQueryProperties,
        json: ObjectProvider<JsonMapper>,
        entityManager: ObjectProvider<EntityManager>,
        transactions: ObjectProvider<PlatformTransactionManager>,
        clock: ObjectProvider<Clock>,
    ): PersistedQueryStore = when (properties.storage) {
        PersistedQueryProperties.Storage.FOLDER -> {
            val folder = properties.folder ?: throw IllegalStateException("sp-core.persisted-queries.folder is required for the FOLDER storage")
            FolderPersistedQueryStore(Path.of(folder), json.getIfAvailable { JsonMapper() })
        }
        PersistedQueryProperties.Storage.DB -> DatabasePersistedQueryStore(
            entityManager.getObject(), transactions.getObject(), clock.getIfAvailable { Clock.systemUTC() },
            Duration.ofSeconds(properties.missTtlSeconds), properties.cacheSize,
        )
    }

    @Bean
    fun spCorePersistedQuerySupport(store: PersistedQueryStore, policy: AccessPolicy, properties: PersistedQueryProperties) =
        SpCorePersistedQuerySupport(store, policy, properties.strict, properties.cacheSize)

    @Bean
    fun spCorePersistedQuerySource(support: SpCorePersistedQuerySupport) = GraphQlSourceBuilderCustomizer { it.configureGraphQl { g -> g.preparsedDocumentProvider(support) } }

    @Bean
    @ConditionalOnBean(Upserts::class)
    fun spCorePersistedQueries(store: PersistedQueryStore, policy: AccessPolicy, upserts: Upserts) = PersistedQueries(store, policy, upserts)

    @Bean
    @ConditionalOnBean(PersistedQueries::class)
    fun spCoreUploadPersistedQueries(queries: ObjectProvider<PersistedQueries>) = UploadPersistedQueriesMutation { queries.getObject() }

    @Bean
    @ConditionalOnBean(PersistedQueries::class)
    fun spCoreReloadPersistedQueries(queries: ObjectProvider<PersistedQueries>) = ReloadPersistedQueriesMutation { queries.getObject() }

    companion object {
        /** Static: adds the entity of the DB storage to whatever the application scans. */
        @JvmStatic
        @Bean
        fun spCorePersistedQueryRegistrar(): BeanPostProcessor = object : BeanPostProcessor {
            override fun postProcessAfterInitialization(bean: Any, beanName: String): Any {
                if (bean !is PersistenceManagedTypes) return bean
                return PersistenceManagedTypes.of((bean.managedClassNames + PersistedQuery::class.java.name).distinct(), bean.managedPackages)
            }
        }
    }
}

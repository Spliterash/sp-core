package ru.spliterash.core.templates.config

import io.micrometer.core.instrument.MeterRegistry
import jakarta.persistence.EntityManager
import jakarta.persistence.EntityManagerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.SmartInitializingSingleton
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.data.read.ReadTransactions
import ru.spliterash.core.data.seed.SpCoreSeed
import ru.spliterash.core.graphql.ApiRegistry
import ru.spliterash.core.graphql.MutationSupport
import ru.spliterash.core.graphql.SpCoreApiAutoConfiguration
import ru.spliterash.core.meta.MetaService
import ru.spliterash.core.meta.SpCoreMetaAutoConfiguration
import ru.spliterash.core.security.policy.AccessPolicy
import ru.spliterash.core.templates.ApplyTemplateMutation
import ru.spliterash.core.templates.BulkApplyTemplatesMutation
import ru.spliterash.core.templates.OverrideTracker
import ru.spliterash.core.templates.RestoreTemplateKeysMutation
import ru.spliterash.core.templates.TemplateApplier
import ru.spliterash.core.templates.TemplateConnections
import ru.spliterash.core.templates.TemplateInstance
import ru.spliterash.core.templates.TemplateInstances
import ru.spliterash.core.templates.TemplatePlanner
import ru.spliterash.core.templates.TemplateRegistry
import ru.spliterash.core.templates.TemplateSettings
import ru.spliterash.core.templates.TemplateStaleness
import ru.spliterash.core.templates.TemplateStore
import ru.spliterash.core.templates.TemplateWiring
import ru.spliterash.core.templates.TemplatedService
import tools.jackson.databind.json.JsonMapper
import java.time.Clock

/** Templates: the registry of definitions, the plan, the apply and the parts of the API that are not generated. */
@AutoConfiguration(after = [HibernateJpaAutoConfiguration::class, SpCoreApiAutoConfiguration::class, SpCoreMetaAutoConfiguration::class])
@ConditionalOnBean(ApiRegistry::class)
class SpCoreTemplatesAutoConfiguration {
    @Bean
    fun spCoreTemplateRegistry(definitions: List<ru.spliterash.core.templates.TemplateDefinition<*, *>>) = TemplateRegistry(definitions)

    @Bean
    fun spCoreTemplateStore(entityManager: EntityManager, registry: TemplateRegistry, api: ObjectProvider<ApiRegistry>, mapper: JsonMapper) =
        TemplateStore(entityManager, registry, { api.getObject() }, mapper)

    @Bean
    fun spCoreTemplatePlanner(entityManager: EntityManager, store: TemplateStore) = TemplatePlanner(entityManager, store)

    @Bean
    fun spCoreTemplateStaleness(entityManager: EntityManager, store: TemplateStore) = TemplateStaleness(entityManager, store)

    @Bean
    fun spCoreTemplateInstances(entityManager: EntityManager, store: TemplateStore, support: MutationSupport) = TemplateInstances(entityManager, store, support)

    @Bean
    fun spCoreOverrideTracker(store: TemplateStore, planner: TemplatePlanner) = OverrideTracker(store, planner)

    @Bean
    fun spCoreTemplatedService(entityManager: EntityManager, store: TemplateStore, planner: TemplatePlanner, support: MutationSupport, staleness: TemplateStaleness, metas: MetaService) =
        TemplatedService(entityManager, store, planner, support, staleness, metas)

    @Bean
    fun spCoreTemplateApplier(
        entityManager: EntityManager, store: TemplateStore, planner: TemplatePlanner, support: MutationSupport, metas: MetaService,
        templated: TemplatedService, clock: Clock, meters: ObjectProvider<MeterRegistry>,
    ) = TemplateApplier(entityManager, store, planner, support, metas, templated, clock, meters.ifAvailable)

    @Bean
    fun spCoreTemplateWiring(entityManager: EntityManager, store: TemplateStore, planner: TemplatePlanner, applier: TemplateApplier, reads: ReadTransactions, policy: AccessPolicy) =
        TemplateWiring(entityManager, store, planner, applier, reads, policy)

    @Bean
    fun spCoreTemplateConnections(store: TemplateStore, entityManager: EntityManager, descriptors: List<ru.spliterash.core.graphql.api.ApiDescriptor<*>>) = TemplateConnections(store, entityManager, descriptors)

    @Bean
    fun spCoreApplyTemplateMutation(applier: TemplateApplier) = ApplyTemplateMutation(applier)

    @Bean
    fun spCoreBulkApplyTemplatesMutation(applier: TemplateApplier) = BulkApplyTemplatesMutation(applier)

    @Bean
    fun spCoreRestoreTemplateKeysMutation(entityManager: EntityManager, store: TemplateStore, support: MutationSupport) = RestoreTemplateKeysMutation(entityManager, store, support)

    /** Writes the default settings of the templates that have none; the test kit calls it again after it empties the tables. */
    @Bean
    fun spCoreTemplateSettingsSeed(store: TemplateStore, tm: PlatformTransactionManager) = SpCoreSeed {
        TransactionTemplate(tm).executeWithoutResult { store.registry.templates.values.forEach { store.settingsRow(it) } }
    }

    @Bean
    fun spCoreTemplateStartup(store: TemplateStore, staleness: TemplateStaleness, tm: PlatformTransactionManager) = SmartInitializingSingleton {
        TransactionTemplate(tm).executeWithoutResult {
            staleness.requireKnownTemplates()
            store.registry.templates.values.forEach { store.settingsRow(it) }
            staleness.revisionsChanged()
        }
    }

    companion object {
        /** Static: adds the entities of the module to whatever the application scans. */
        @JvmStatic
        @Bean
        fun spCoreTemplateEntities(): BeanPostProcessor = object : BeanPostProcessor {
            override fun postProcessAfterInitialization(bean: Any, beanName: String): Any {
                if (bean !is PersistenceManagedTypes) return bean
                return PersistenceManagedTypes.of((bean.managedClassNames + TemplateInstance::class.java.name + TemplateSettings::class.java.name).distinct(), bean.managedPackages)
            }
        }
    }
}

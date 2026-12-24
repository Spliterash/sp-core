package ru.spliterash.core.graphql

import org.springframework.context.annotation.Role
import org.springframework.beans.factory.config.BeanDefinition
import jakarta.persistence.EntityManager
import jakarta.persistence.EntityManagerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnResource
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.graphql.autoconfigure.GraphQlAutoConfiguration
import org.springframework.boot.graphql.autoconfigure.GraphQlSourceBuilderCustomizer
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.core.io.ClassPathResource
import org.springframework.graphql.execution.BatchLoaderRegistry
import org.springframework.graphql.execution.DataFetcherExceptionResolver
import org.springframework.graphql.execution.RuntimeWiringConfigurer
import ru.spliterash.core.data.concurrency.ConstraintViolationResolver
import ru.spliterash.core.data.concurrency.MutationTransaction
import ru.spliterash.core.data.config.SpCoreConcurrencyAutoConfiguration
import ru.spliterash.core.data.config.SpCoreProperties
import ru.spliterash.core.data.read.ReadTransactions
import ru.spliterash.core.graphql.api.ActionProvider
import ru.spliterash.core.graphql.api.ApiDescriptor
import ru.spliterash.core.graphql.api.CrudOperations
import ru.spliterash.core.graphql.api.CustomConnectionProvider
import ru.spliterash.core.annotations.ErrorFields
import ru.spliterash.core.data.outbox.Outbox
import ru.spliterash.core.graphql.scheduled.AnonymousAuthor
import ru.spliterash.core.graphql.scheduled.OperationAuthor
import ru.spliterash.core.graphql.scheduled.ScheduledOperationTask
import ru.spliterash.core.graphql.scheduled.ScheduledOperations
import ru.spliterash.core.graphql.api.JsonDescriptor
import ru.spliterash.core.graphql.api.PolyDescriptor
import ru.spliterash.core.graphql.query.FilterOperation
import ru.spliterash.core.graphql.query.QueryEngine
import ru.spliterash.core.security.config.SpCoreSecurityAutoConfiguration
import ru.spliterash.core.security.policy.AccessPolicy
import java.util.ServiceLoader

/** The API of an application that applied the sp-core plugin: it starts only when the plugin wrote the manifest. */
@AutoConfiguration(after = [HibernateJpaAutoConfiguration::class, SpCoreConcurrencyAutoConfiguration::class, SpCoreSecurityAutoConfiguration::class, ru.spliterash.core.data.config.SpCoreOutboxAutoConfiguration::class], before = [GraphQlAutoConfiguration::class])
@ConditionalOnBean(EntityManagerFactory::class)
@ConditionalOnResource(resources = ["classpath:META-INF/sp-core/manifest.json"])
@EnableConfigurationProperties(ApiProperties::class)
class SpCoreApiAutoConfiguration {
    @Bean
    fun spCoreManifest(): Manifest = Manifest.load()

    @Bean
    fun spCoreSchemaIndex() = SchemaIndex.load()

    @Bean
    fun spCoreApiRegistry(
        descriptors: List<ApiDescriptor<*>>,
        jsons: List<JsonDescriptor<*>>,
        polys: List<PolyDescriptor<*>>,
        cruds: List<CrudOperations<*>>,
        actions: List<ActionProvider>,
        connections: List<CustomConnectionProvider>,
        manifest: Manifest,
    ) = ApiRegistry(descriptors, jsons, polys, cruds, actions, connections, ServiceLoader.load(ErrorFields::class.java).toList(), manifest)

    @Bean
    fun spCoreReferenceGroups(entityManager: EntityManager, registry: ObjectProvider<ApiRegistry>, policy: AccessPolicy) =
        ReferenceGroups(entityManager, { registry.getObject() }, policy)

    @Bean
    fun spCoreMutationSupport(
        entityManager: EntityManager,
        policy: AccessPolicy,
        registry: ObjectProvider<ApiRegistry>,
        groups: ReferenceGroups,
        properties: ApiProperties,
        events: ObjectProvider<ru.spliterash.core.data.events.EntityEvents>,
        history: ObjectProvider<ru.spliterash.core.data.audit.HistoryRestore>,
    ) = MutationSupport(entityManager, policy, { registry.getObject() }, groups, properties, events.ifAvailable, history.ifAvailable)

    @Bean
    fun spCoreChangeGroupRollback(
        support: MutationSupport,
        history: ObjectProvider<ru.spliterash.core.data.audit.HistoryRestore>,
        registry: ObjectProvider<ApiRegistry>,
        metas: ObjectProvider<ru.spliterash.core.graphql.api.MetaRollback>,
    ) = ChangeGroupRollback(support, { history.getObject() }, { registry.getObject() }, metas.orderedStream().toList())

    @Bean
    fun spCoreRollbackPermission() = ru.spliterash.core.security.config.BuiltinPermissions(listOf(ChangeGroupRollback.PERMISSION))

    @Bean
    fun spCoreApiErrorMapper(registry: ObjectProvider<ApiRegistry>, reads: ReadTransactions, entityManager: EntityManager) =
        ApiErrorMapper({ registry.getObject() }, reads, entityManager, ServiceLoader.load(ErrorFields::class.java).toList())

    @Bean
    fun spCoreQueryEngine(entityManager: EntityManager, registry: ObjectProvider<ApiRegistry>, properties: ApiProperties, reads: ReadTransactions, policy: AccessPolicy, operations: ObjectProvider<FilterOperation>) =
        QueryEngine(entityManager, { registry.getObject() }, properties, reads, policy, operations.orderedStream().toList())

    @Bean
    @ConditionalOnMissingBean
    fun spCoreEntityAccessor(registry: ObjectProvider<ApiRegistry>): ru.spliterash.core.security.policy.EntityAccessor = RegistryAccessor { registry.getObject() }

    @Bean
    fun spCoreEntitySubscriptionEngine(
        policy: AccessPolicy,
        engine: QueryEngine,
        registry: ObjectProvider<ApiRegistry>,
        bus: ObjectProvider<ru.spliterash.core.data.events.LocalEventBus>,
        sources: ObjectProvider<ru.spliterash.core.data.events.SubscriptionSources>,
        snapshots: ObjectProvider<ru.spliterash.core.data.events.EntitySnapshots>,
        entityManager: EntityManager,
        reads: ReadTransactions,
        settings: SpCoreProperties,
    ) = EntitySubscriptionEngine(policy, engine, { registry.getObject() }, { bus.getObject() }, { sources.getObject() }, { snapshots.getObject() }, entityManager, reads, settings.events.subscriberBuffer)

    @Bean
    fun spCoreSubscriptionLagResolver(): org.springframework.graphql.execution.SubscriptionExceptionResolver = SubscriptionLagResolver()

    @Bean
    fun spCoreConstraintCatalogVerifier(dataSource: javax.sql.DataSource, manifest: ObjectProvider<Manifest>) = ConstraintCatalogVerifier(dataSource) { manifest.getObject() }

    @Bean
    fun spCoreApiConstraintResolver(manifest: ObjectProvider<Manifest>): ConstraintViolationResolver = ApiConstraintResolver { manifest.getObject() }

    @Bean
    fun spCoreApiWiring(
        registry: ApiRegistry,
        schema: SchemaIndex,
        engine: QueryEngine,
        transaction: MutationTransaction,
        errors: ApiErrorMapper,
        policy: AccessPolicy,
        properties: ApiProperties,
        loaders: BatchLoaderRegistry,
        search: GlobalSearch,
        groups: ReferenceGroups,
        reads: ReadTransactions,
        catalog: ru.spliterash.core.security.policy.PermissionCatalog,
        history: ObjectProvider<ru.spliterash.core.data.audit.HistoryReader>,
        scheduled: ObjectProvider<ScheduledOperations>,
        runtimeMutations: ObjectProvider<RuntimeMutation>,
        subscriptions: EntitySubscriptionEngine,
        rollback: ChangeGroupRollback,
    ): RuntimeWiringConfigurer = ApiWiring(registry, schema, engine, transaction, errors, policy, properties, loaders, search, groups, reads, catalog, history.ifAvailable, { scheduled.ifAvailable }, { runtimeMutations.orderedStream().toList() }, subscriptions, rollback)

    @Bean
    @ConditionalOnBean(Outbox::class)
    fun spCoreScheduleBuiltins() = ru.spliterash.core.security.config.BuiltinPermissions(listOf(ru.spliterash.core.graphql.scheduled.SchedulePermissions.Schedule, ru.spliterash.core.graphql.scheduled.SchedulePermissions.Cancel))

    @Bean
    fun spCoreApiSchema(): GraphQlSourceBuilderCustomizer =
        GraphQlSourceBuilderCustomizer { it.schemaResources(ClassPathResource(Manifest.SCHEMA_LOCATION)) }

    @Bean
    @ConditionalOnMissingBean(ApiExceptionResolver::class)
    fun spCoreApiExceptionResolver(): DataFetcherExceptionResolver = ApiExceptionResolver()

    @Bean
    fun spCoreGlobalSearch(entityManager: EntityManager, registry: ObjectProvider<ApiRegistry>, manifest: Manifest, policy: AccessPolicy, reads: ReadTransactions, properties: ApiProperties) =
        GlobalSearch(entityManager, { registry.getObject() }, manifest, policy, reads, properties)

    @Bean
    @ConditionalOnMissingBean
    fun spCoreOperationAuthor(contexts: ObjectProvider<ru.spliterash.core.security.principal.SecurityContexts>): OperationAuthor =
        contexts.ifAvailable?.let { SecurityOperationAuthor(it) } ?: AnonymousAuthor

    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnBean(Outbox::class)
    fun spCoreScheduledOperations(
        entityManager: EntityManager,
        support: MutationSupport,
        outbox: ObjectProvider<Outbox>,
        transaction: MutationTransaction,
        clock: java.time.Clock,
        author: OperationAuthor,
        source: ObjectProvider<org.springframework.graphql.execution.GraphQlSource>,
        service: ObjectProvider<org.springframework.graphql.ExecutionGraphQlService>,
        json: tools.jackson.databind.json.JsonMapper,
    ) = ScheduledOperations(entityManager, support, { outbox.getObject() }, transaction, clock, author, { source.getObject().schema() }, { service.getObject() }, json)

    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnBean(ScheduledOperations::class)
    fun spCoreScheduledOperationTask(operations: ObjectProvider<ScheduledOperations>) = ScheduledOperationTask { operations.getObject() }

    @Bean
    fun spCoreApiLimits(properties: ApiProperties): graphql.execution.instrumentation.Instrumentation = ApiLimitsInstrumentation(properties)

    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnClass(org.springframework.graphql.server.WebGraphQlInterceptor::class)
    fun spCoreIntrospectionControl(): org.springframework.graphql.server.WebGraphQlInterceptor = IntrospectionControlInterceptor()

    companion object {
        /** Static: an advisor is created before other beans. */
        @JvmStatic
        @Bean
        @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
        fun spCoreApiQueryGuard(policy: ObjectProvider<AccessPolicy>, registry: ObjectProvider<ApiRegistry>) = ApiQueryGuard({ policy.getObject() }, { registry.getObject() })

        /** Static: adds the entity of scheduled operations to whatever the application scans. */
        @JvmStatic
        @Bean
        fun spCoreScheduledOperationRegistrar(): org.springframework.beans.factory.config.BeanPostProcessor = object : org.springframework.beans.factory.config.BeanPostProcessor {
            override fun postProcessAfterInitialization(bean: Any, beanName: String): Any {
                if (bean !is org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes) return bean
                return org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes.of(
                    (bean.managedClassNames + ru.spliterash.core.graphql.scheduled.ScheduledOperation::class.java.name).distinct(),
                    bean.managedPackages,
                )
            }
        }
    }
}

package ru.spliterash.core.data.config

import jakarta.persistence.EntityManager
import jakarta.persistence.EntityManagerFactory
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.context.annotation.Bean
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes
import ru.spliterash.core.data.audit.HistoryReader
import ru.spliterash.core.data.audit.HistoryRestore
import ru.spliterash.core.data.audit.SpCoreRevision
import ru.spliterash.core.data.audit.SpCoreRevisionListener
import ru.spliterash.core.data.concurrency.ConstraintViolationResolver
import ru.spliterash.core.data.concurrency.ForeignKeyViolationResolver
import ru.spliterash.core.data.concurrency.MutationTransaction
import ru.spliterash.core.data.concurrency.ReferenceFinder
import ru.spliterash.core.data.read.ReadTransactions

/** The Envers revision entity and the readers and restorers of history. */
@AutoConfiguration(after = [HibernateJpaAutoConfiguration::class, SpCoreConcurrencyAutoConfiguration::class])
class SpCoreAuditAutoConfiguration {
    @Bean
    @ConditionalOnBean(EntityManagerFactory::class)
    @ConditionalOnMissingBean
    fun spCoreRevisionListener(clock: java.time.Clock, context: org.springframework.beans.factory.ObjectProvider<ru.spliterash.core.data.audit.AuditContextProvider>) =
        SpCoreRevisionListener(clock, context)

    @Bean
    @ConditionalOnBean(EntityManagerFactory::class)
    @ConditionalOnMissingBean
    fun spCoreReferenceFinder(entityManager: EntityManager) = ReferenceFinder(entityManager)

    @Bean
    @ConditionalOnBean(EntityManagerFactory::class)
    fun spCoreForeignKeyViolationResolver(reads: ReadTransactions, finder: ReferenceFinder): ConstraintViolationResolver =
        ForeignKeyViolationResolver(reads, finder)

    @Bean
    @ConditionalOnBean(EntityManagerFactory::class)
    @ConditionalOnMissingBean
    fun spCoreHistoryReader(entityManager: EntityManager, reads: ReadTransactions) = HistoryReader(entityManager, reads)

    @Bean
    @ConditionalOnBean(EntityManagerFactory::class)
    @ConditionalOnMissingBean
    fun spCoreHistoryRestore(
        mutations: MutationTransaction,
        entityManager: EntityManager,
        entityManagerFactory: EntityManagerFactory,
        properties: SpCoreProperties,
    ) = HistoryRestore(mutations, entityManager, entityManagerFactory, properties)

    companion object {
        /** Static: adds the revision entity to whatever the application scans, whichever way it scans. */
        @JvmStatic
        @Bean
        fun spCoreRevisionEntityRegistrar(): BeanPostProcessor = object : BeanPostProcessor {
            override fun postProcessAfterInitialization(bean: Any, beanName: String): Any {
                if (bean !is PersistenceManagedTypes) return bean
                return PersistenceManagedTypes.of(
                    (bean.managedClassNames + SpCoreRevision::class.java.name).distinct(),
                    bean.managedPackages,
                )
            }
        }
    }
}

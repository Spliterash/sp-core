package ru.spliterash.core.data.config

import jakarta.persistence.EntityManager
import jakarta.persistence.EntityManagerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.transaction.PlatformTransactionManager
import ru.spliterash.core.data.concurrency.ConflictRetry
import ru.spliterash.core.data.concurrency.ConstraintViolationResolver
import ru.spliterash.core.data.concurrency.Counters
import ru.spliterash.core.data.concurrency.MutationTransaction
import ru.spliterash.core.data.concurrency.RowLocks
import ru.spliterash.core.data.concurrency.Upserts
import ru.spliterash.core.data.events.ChangeNotifier
import ru.spliterash.core.data.read.ReadTransactions
import java.time.Clock

/** Transaction and concurrency helpers: mutations, reads, retries, row locks, counters and upserts. */
@AutoConfiguration(after = [HibernateJpaAutoConfiguration::class, SpCoreDataAutoConfiguration::class])
@ConditionalOnBean(EntityManagerFactory::class)
class SpCoreConcurrencyAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean
    fun spCoreReadTransactions(transactionManager: PlatformTransactionManager) = ReadTransactions(transactionManager)

    @Bean
    @ConditionalOnMissingBean
    fun spCoreMutationTransaction(
        transactionManager: PlatformTransactionManager,
        reads: ReadTransactions,
        entityManager: EntityManager,
        entityManagerFactory: EntityManagerFactory,
        resolvers: ObjectProvider<ConstraintViolationResolver>,
    ) = MutationTransaction(transactionManager, reads, entityManager, entityManagerFactory, resolvers.orderedStream().toList())

    @Bean
    @ConditionalOnMissingBean
    fun spCoreConflictRetry(transactionManager: PlatformTransactionManager) = ConflictRetry(transactionManager)

    @Bean
    @ConditionalOnMissingBean
    fun spCoreRowLocks(entityManager: EntityManager, properties: SpCoreProperties) = RowLocks(entityManager, properties)

    @Bean
    @ConditionalOnMissingBean
    fun spCoreCounters(entityManager: EntityManager, notifier: ObjectProvider<ChangeNotifier>) = Counters(entityManager, notifier.ifAvailable)

    @Bean
    @ConditionalOnMissingBean
    fun spCoreWindowQueries(entityManager: EntityManager) = ru.spliterash.core.data.query.WindowQueries(entityManager)

    @Bean
    @ConditionalOnMissingBean
    fun spCoreSequenceValues(entityManager: EntityManager) = ru.spliterash.core.internal.sql.SequenceValues(entityManager)

    @Bean
    @ConditionalOnMissingBean
    fun spCoreUpserts(entityManager: EntityManager, clock: Clock, notifier: ObjectProvider<ChangeNotifier>) =
        Upserts(entityManager, clock, notifier.ifAvailable)
}

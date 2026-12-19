package ru.spliterash.core.statemachine.config

import com.github.kagkarlsson.scheduler.Scheduler
import io.micrometer.core.instrument.MeterRegistry
import jakarta.persistence.EntityManager
import jakarta.persistence.EntityManagerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes
import org.springframework.transaction.PlatformTransactionManager
import ru.spliterash.core.data.concurrency.RowLocks
import ru.spliterash.core.data.config.SpCoreConcurrencyAutoConfiguration
import ru.spliterash.core.graphql.scheduled.OperationAuthor
import ru.spliterash.core.statemachine.StateMachine
import ru.spliterash.core.statemachine.StateMachineRegistry
import ru.spliterash.core.statemachine.StateMachineRuntime
import ru.spliterash.core.statemachine.StateMetrics
import ru.spliterash.core.statemachine.StateTimeoutTask
import ru.spliterash.core.statemachine.StateTimers
import ru.spliterash.core.statemachine.StateTransitionLog
import ru.spliterash.core.statemachine.StateTransitionLogApiDescriptor
import ru.spliterash.core.statemachine.StateTransitionLogPermissionCatalog
import ru.spliterash.core.statemachine.TransitionLog
import java.time.Clock

/** State machines: the registry, the timers on db-scheduler, the journal and the metrics. */
@AutoConfiguration(after = [HibernateJpaAutoConfiguration::class, SpCoreConcurrencyAutoConfiguration::class])
@ConditionalOnBean(EntityManagerFactory::class)
@Import(StateTransitionLogPermissionCatalog::class, StateTransitionLogApiDescriptor::class)
class SpCoreStateMachineAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean
    fun spCoreStateMetrics(meters: ObjectProvider<MeterRegistry>) = StateMetrics(meters.ifAvailable)

    /** Timers need db-scheduler; without it a machine that declares one stops the startup. */
    @Bean
    @ConditionalOnBean(Scheduler::class)
    fun spCoreStateTimers(scheduler: ObjectProvider<Scheduler>) = StateTimers { scheduler.getObject() }

    @Bean
    @ConditionalOnBean(Scheduler::class)
    fun spCoreStateTimeoutTask(registry: ObjectProvider<StateMachineRegistry>, timers: ObjectProvider<StateTimers>, tm: PlatformTransactionManager, clock: Clock) =
        StateTimeoutTask({ registry.getObject() }, { timers.getObject() }, tm, clock)

    @Bean
    @ConditionalOnMissingBean
    fun spCoreTransitionLog(entityManager: EntityManager, author: ObjectProvider<OperationAuthor>) = TransitionLog(entityManager) { author.ifAvailable }

    @Bean
    @ConditionalOnMissingBean
    fun spCoreStateMachineRuntime(
        clock: Clock,
        entityManager: EntityManager,
        locks: RowLocks,
        timers: ObjectProvider<StateTimers>,
        log: TransitionLog,
        metrics: StateMetrics,
    ) = StateMachineRuntime(clock, entityManager, locks, timers.ifAvailable, log, metrics)

    @Bean
    fun spCoreTransitionsConnections(machines: ObjectProvider<StateMachineRegistry>, manifest: ObjectProvider<ru.spliterash.core.graphql.Manifest>, entityManager: EntityManager) =
        ru.spliterash.core.statemachine.TransitionsConnections(machines, manifest, entityManager)

    @Bean
    @ConditionalOnMissingBean
    fun spCoreStateMachineRegistry(machines: List<StateMachine<*, *, *>>, runtime: StateMachineRuntime, emf: EntityManagerFactory) =
        StateMachineRegistry(machines, runtime, emf)

    companion object {
        /** Static: adds the journal entity to whatever the application scans. */
        @JvmStatic
        @Bean
        fun spCoreStateJournalRegistrar(): BeanPostProcessor = object : BeanPostProcessor {
            override fun postProcessAfterInitialization(bean: Any, beanName: String): Any {
                if (bean !is PersistenceManagedTypes) return bean
                return PersistenceManagedTypes.of((bean.managedClassNames + StateTransitionLog::class.java.name).distinct(), bean.managedPackages)
            }
        }
    }
}

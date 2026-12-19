package ru.spliterash.core.test

import com.github.kagkarlsson.scheduler.Scheduler
import com.github.kagkarlsson.scheduler.boot.autoconfigure.DbSchedulerAutoConfiguration
import com.github.kagkarlsson.scheduler.boot.config.DbSchedulerOverrides
import com.github.kagkarlsson.scheduler.task.Task
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.annotation.Bean
import org.springframework.context.event.EventListener
import org.springframework.core.env.Environment
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer
import org.springframework.graphql.ExecutionGraphQlService
import java.time.Clock
import javax.sql.DataSource

@AutoConfiguration(after = [DbSchedulerAutoConfiguration::class, org.springframework.boot.graphql.autoconfigure.GraphQlAutoConfiguration::class])
class SpCoreTestAutoConfiguration {
    @Bean
    @ConditionalOnBean(Scheduler::class)
    fun spCoreScheduledTasks(
        scheduler: Scheduler,
        dataSource: DataSource,
        tasks: List<Task<*>>,
        clock: Clock,
        overrides: ObjectProvider<DbSchedulerOverrides>,
        environment: Environment,
    ) = ScheduledTasks(scheduler, dataSource, tasks, clock, overrides).also { drain ->
        if (environment.getProperty("sp-core.test.outbox-manual", Boolean::class.java, false)) manual = drain
    }

    @Bean
    fun spCoreSqlCapture() = HibernatePropertiesCustomizer { it.putIfAbsent("hibernate.session_factory.statement_inspector", SqlCaptureInspector()) }

    @Bean
    @ConditionalOnBean(ExecutionGraphQlService::class)
    fun spCoreGraphQlHarness(service: ExecutionGraphQlService, resolver: ObjectProvider<ru.spliterash.core.security.principal.PrincipalResolver>) =
        GraphQlHarness(service, resolver = resolver.getIfAvailable { ru.spliterash.core.security.principal.TokenPrincipalResolver() })

    private var manual: ScheduledTasks? = null

    // The starter starts the scheduler when the context is ready; pausing earlier would be undone by that start.
    @EventListener(ApplicationReadyEvent::class)
    fun pauseForManualOutbox() {
        manual?.takeOver()
    }
}

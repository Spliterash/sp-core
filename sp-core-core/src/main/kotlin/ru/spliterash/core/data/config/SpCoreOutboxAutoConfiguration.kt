package ru.spliterash.core.data.config

import com.github.kagkarlsson.scheduler.Scheduler
import com.github.kagkarlsson.scheduler.boot.autoconfigure.DbSchedulerAutoConfiguration
import com.github.kagkarlsson.scheduler.boot.config.DbSchedulerOverrides
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.context.annotation.Bean
import ru.spliterash.core.data.outbox.Outbox
import ru.spliterash.core.data.outbox.OutboxTask
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import javax.sql.DataSource

/** Transactional outbox on db-scheduler: JSON task data, the application clock, one scheduler task per [OutboxTask] bean. */
@AutoConfiguration(before = [DbSchedulerAutoConfiguration::class], after = [SpCoreDataAutoConfiguration::class])
@ConditionalOnClass(Scheduler::class)
@ConditionalOnProperty("db-scheduler.enabled", matchIfMissing = true)
class SpCoreOutboxAutoConfiguration {
    /** The scheduler asks the application clock, so tests that move it move the scheduler too. */
    @Bean
    @ConditionalOnMissingBean(com.github.kagkarlsson.scheduler.Clock::class)
    fun spCoreSchedulerClock(clock: Clock) = com.github.kagkarlsson.scheduler.Clock { clock.instant() }

    @Bean
    @ConditionalOnMissingBean(DbSchedulerOverrides::class)
    fun spCoreSchedulerOverrides(mapper: ObjectProvider<JsonMapper>): DbSchedulerOverrides =
        DbSchedulerOverrides.builder().serializer(JacksonSerializer(mapper.getIfAvailable { JsonMapper() })).build()

    @Bean
    @ConditionalOnMissingBean
    fun spCoreOutbox(scheduler: Scheduler, dataSource: DataSource, clock: Clock) = Outbox(scheduler, dataSource, clock)

    companion object {
        /** Static: it must run before the scheduler collects its task beans. */
        @JvmStatic
        @Bean
        fun spCoreOutboxTaskRegistrar(): BeanDefinitionRegistryPostProcessor = OutboxTaskRegistrar()
    }
}

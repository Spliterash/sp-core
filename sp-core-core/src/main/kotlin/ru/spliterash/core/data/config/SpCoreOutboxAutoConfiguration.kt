package ru.spliterash.core.data.config

import com.github.kagkarlsson.scheduler.Scheduler
import com.github.kagkarlsson.scheduler.boot.autoconfigure.DbSchedulerAutoConfiguration
import com.github.kagkarlsson.scheduler.boot.config.DbSchedulerOverrides
import com.github.kagkarlsson.scheduler.serializer.Serializer
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.beans.factory.BeanFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.config.BeanDefinition
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory
import org.springframework.beans.factory.support.BeanDefinitionRegistry
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor
import org.springframework.beans.factory.support.GenericBeanDefinition
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.context.annotation.Bean
import org.springframework.transaction.PlatformTransactionManager
import ru.spliterash.core.data.outbox.Outbox
import ru.spliterash.core.data.outbox.OutboxFailureHandler
import ru.spliterash.core.data.outbox.OutboxTask
import ru.spliterash.core.data.outbox.OutboxTaskAdapter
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

internal class JacksonSerializer(private val mapper: JsonMapper) : Serializer {
    override fun serialize(data: Any?): ByteArray? = data?.let { mapper.writeValueAsBytes(it) }

    override fun <T : Any> deserialize(clazz: Class<T>, serializedData: ByteArray?): T? = serializedData?.let { mapper.readValue(it, clazz) }
}

/** For every [OutboxTask] bean definition registers the scheduler task that runs it. */
internal class OutboxTaskRegistrar : BeanDefinitionRegistryPostProcessor {
    override fun postProcessBeanDefinitionRegistry(registry: BeanDefinitionRegistry) = Unit

    override fun postProcessBeanFactory(beanFactory: ConfigurableListableBeanFactory) {
        val registry = beanFactory as BeanDefinitionRegistry
        for (beanName in beanFactory.getBeanNamesForType(OutboxTask::class.java, true, false)) {
            val definition = GenericBeanDefinition().apply {
                setBeanClass(OutboxTaskAdapter::class.java)
                role = BeanDefinition.ROLE_INFRASTRUCTURE
                setInstanceSupplier { adapter(beanFactory, beanName) }
            }
            registry.registerBeanDefinition("$beanName\$outboxTask", definition)
        }
    }

    private fun adapter(beans: BeanFactory, beanName: String): OutboxTaskAdapter {
        // Created while the scheduler starts, so a task bean must not inject Outbox directly (use ObjectProvider or @Lazy).
        @Suppress("UNCHECKED_CAST")
        val task = beans.getBean(beanName) as OutboxTask<Any>
        val clock = beans.getBean(Clock::class.java)
        val handler = OutboxFailureHandler(
            task.name,
            policy = { (beans.getBean(beanName) as OutboxTask<*>).retry },
            clock = clock,
            meters = { beans.getBeanProvider(MeterRegistry::class.java).ifAvailable },
        )
        return OutboxTaskAdapter(beanName, beans, beans.getBean(PlatformTransactionManager::class.java), task.name, task.dataType, handler)
    }
}

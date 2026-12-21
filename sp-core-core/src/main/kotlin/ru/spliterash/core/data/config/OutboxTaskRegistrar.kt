package ru.spliterash.core.data.config

import io.micrometer.core.instrument.MeterRegistry
import org.springframework.beans.factory.BeanFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.config.BeanDefinition
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory
import org.springframework.beans.factory.support.BeanDefinitionRegistry
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor
import org.springframework.beans.factory.support.GenericBeanDefinition
import org.springframework.transaction.PlatformTransactionManager
import ru.spliterash.core.data.outbox.Outbox
import ru.spliterash.core.data.outbox.OutboxFailureHandler
import ru.spliterash.core.data.outbox.OutboxTask
import ru.spliterash.core.data.outbox.OutboxTaskAdapter
import java.time.Clock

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

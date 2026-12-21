package ru.spliterash.core.data.config

import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import jakarta.persistence.EntityManager
import jakarta.persistence.EntityManagerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration
import org.springframework.context.ApplicationEventPublisher
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment
import org.springframework.data.redis.connection.RedisConnectionFactory
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.listener.ChannelTopic
import org.springframework.data.redis.listener.RedisMessageListenerContainer
import ru.spliterash.core.data.events.ChangeNotifier
import ru.spliterash.core.data.events.EntityEvents
import ru.spliterash.core.data.events.EntitySnapshots
import ru.spliterash.core.data.events.EventTransport
import ru.spliterash.core.data.events.HibernateChangeListener
import ru.spliterash.core.data.events.LocalEventBus
import ru.spliterash.core.data.events.LocalOnlyTransport
import ru.spliterash.core.data.events.PostCommit
import ru.spliterash.core.data.events.RedisEventReceiver
import ru.spliterash.core.data.events.RedisEventTransport
import ru.spliterash.core.data.events.SubscriptionSources
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.util.UUID

/** Synchronous entity events and the after-commit notifications for subscriptions, locally or through Redis. */
@AutoConfiguration(after = [HibernateJpaAutoConfiguration::class, SpCoreDataAutoConfiguration::class])
@ConditionalOnBean(EntityManagerFactory::class)
class SpCoreEventsAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean
    fun spCoreEntityEvents(publisher: ApplicationEventPublisher, entityManager: EntityManager) = EntityEvents(publisher, entityManager)

    @Bean
    @ConditionalOnMissingBean
    fun spCoreSubscriptionSources() = SubscriptionSources()

    @Bean
    @ConditionalOnMissingBean
    fun spCoreLocalEventBus() = LocalEventBus()

    @Bean
    @ConditionalOnMissingBean
    fun spCoreEntitySnapshots(entityManager: EntityManager, mapper: ObjectProvider<JsonMapper>) =
        EntitySnapshots(entityManager, mapper.getIfAvailable { JsonMapper() })

    @Bean
    @ConditionalOnMissingBean(EventTransport::class)
    fun spCoreLocalOnlyTransport(): EventTransport = LocalOnlyTransport

    @Bean
    @ConditionalOnMissingBean
    fun spCoreChangeNotifier(
        sources: SubscriptionSources,
        bus: LocalEventBus,
        transport: EventTransport,
        clock: Clock,
        mapper: ObjectProvider<JsonMapper>,
    ) = ChangeNotifier(sources, bus, transport, clock, mapper.getIfAvailable { JsonMapper() })

    @Bean
    @ConditionalOnMissingBean
    fun spCorePostCommit(notifier: ChangeNotifier) = PostCommit(notifier)

    @Bean
    fun spCoreHibernateChangeListener(notifier: ChangeNotifier, snapshots: EntitySnapshots, entityManagerFactory: EntityManagerFactory) =
        HibernateChangeListener(notifier, snapshots, entityManagerFactory)

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(RedisConnectionFactory::class)
    @ConditionalOnProperty("sp-core.events.transport", havingValue = "redis")
    class RedisTransport {
        private val instanceId = UUID.randomUUID().toString()

        @Bean
        fun spCoreEventTransport(
            template: StringRedisTemplate,
            mapper: ObjectProvider<JsonMapper>,
            meters: ObjectProvider<MeterRegistry>,
            properties: SpCoreProperties,
            environment: Environment,
        ): EventTransport {
            val failures = meters.getIfAvailable { SimpleMeterRegistry() }.counter("sp_core_events_publish_failures")
            return RedisEventTransport(template, mapper.getIfAvailable { JsonMapper() }, channel(properties, environment), instanceId, properties.events.maxMessageBytes, failures)
        }

        @Bean
        fun spCoreEventsListenerContainer(
            factory: RedisConnectionFactory,
            bus: LocalEventBus,
            mapper: ObjectProvider<JsonMapper>,
            properties: SpCoreProperties,
            environment: Environment,
        ) = RedisMessageListenerContainer().apply {
            setConnectionFactory(factory)
            addMessageListener(RedisEventReceiver(mapper.getIfAvailable { JsonMapper() }, bus, instanceId), ChannelTopic(channel(properties, environment)))
        }

        private fun channel(properties: SpCoreProperties, environment: Environment) =
            "${properties.events.channelPrefix}:${environment.getProperty("spring.application.name", "application")}:events"
    }
}

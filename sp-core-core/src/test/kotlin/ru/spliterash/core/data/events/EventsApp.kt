package ru.spliterash.core.data.events

import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.persistence.autoconfigure.EntityScan
import org.springframework.context.annotation.Bean
import org.springframework.context.event.EventListener
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import ru.spliterash.core.data.events.model.Tag
import ru.spliterash.core.test.MutableClock
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

/** Collects the synchronous events; can be told to fail. */
class TagListener {
    val created = CopyOnWriteArrayList<String>()
    val updated = CopyOnWriteArrayList<Pair<String, String>>()
    @Volatile var failOnCreate = false

    @EventListener
    fun on(event: EntityCreatedEvent<Tag>) {
        created += event.entity.name
        check(!failOnCreate) { "listener failed" }
    }

    @EventListener
    fun on(event: EntityUpdatedEvent<Tag>) {
        updated += event.before.name to event.entity.name
    }
}

@SpringBootConfiguration
@EnableAutoConfiguration
@EntityScan(basePackageClasses = [Tag::class])
class EventsApp {
    @Bean
    fun clock() = MutableClock(Instant.parse("2026-01-01T00:00:00Z"))

    @Bean
    fun meters(): MeterRegistry = SimpleMeterRegistry()

    @Bean
    fun tagListener() = TagListener()
}

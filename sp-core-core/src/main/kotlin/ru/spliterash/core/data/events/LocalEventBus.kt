package ru.spliterash.core.data.events

import reactor.core.Exceptions
import reactor.core.publisher.Flux
import reactor.core.publisher.Sinks
import reactor.core.scheduler.Schedulers
import java.util.concurrent.ConcurrentHashMap

/** Delivery of notifications to subscribers of this instance: one multicast sink per topic. */
class LocalEventBus {
    private val sinks = ConcurrentHashMap<String, Sinks.Many<ChangeNotification>>()

    fun publish(notification: ChangeNotification) {
        val sink = sinks[notification.topic] ?: return
        // A sink accepts one emitter at a time.
        synchronized(sink) { sink.tryEmitNext(notification) }
    }

    /**
     * The notifications of [topic], delivered on a thread of their own: the committing thread only puts them into the buffer of the
     * subscriber. One that falls behind by more than the buffer gets what is buffered and then a [SubscriberLaggedException].
     */
    fun subscribe(topic: String): Flux<ChangeNotification> =
        sinks.computeIfAbsent(topic) { Sinks.many().multicast().directBestEffort() }.asFlux()
            .onBackpressureBuffer(BUFFER)
            .onErrorMap(Exceptions::isOverflow) { SubscriberLaggedException(topic) }
            .publishOn(Schedulers.boundedElastic())

    private companion object {
        const val BUFFER = 100_000
    }
}

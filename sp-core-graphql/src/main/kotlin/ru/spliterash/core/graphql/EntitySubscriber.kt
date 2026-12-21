package ru.spliterash.core.graphql

import reactor.core.publisher.Flux
import reactor.core.publisher.Sinks
import reactor.core.scheduler.Schedulers
import ru.spliterash.core.data.events.ChangeKind
import ru.spliterash.core.data.events.SubscriberLaggedException
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue

/**
 * One open subscription: what it wants, and its own buffer, so a slow client delays nobody.
 *
 * @property path where a wanted entity holds one of [ids]; null when every change has to be looked at.
 * @property unrestricted whether everything is wanted, so not even the state of the entity is needed to decide.
 */
internal class EntitySubscriber(
    private val topic: String,
    private val kinds: Set<ChangeKind>,
    val path: List<String>?,
    val ids: Set<UUID>,
    val unrestricted: Boolean,
    buffer: Int,
    private val accepts: (Any) -> Boolean,
) {
    private val sink = Sinks.many().unicast().onBackpressureBuffer(LinkedBlockingQueue<EntityEventValue>(buffer))

    val events: Flux<EntityEventValue> = sink.asFlux().publishOn(Schedulers.boundedElastic(), 1)

    fun wants(kind: ChangeKind, entity: Any?): Boolean = kind in kinds && (unrestricted || (entity != null && accepts(entity)))

    fun send(event: EntityEventValue) {
        if (sink.tryEmitNext(event) == Sinks.EmitResult.FAIL_OVERFLOW) lagged()
    }

    /** Ends the subscription after what is buffered: the client learns that it missed something. */
    fun lagged() {
        sink.tryEmitError(SubscriberLaggedException(topic))
    }
}

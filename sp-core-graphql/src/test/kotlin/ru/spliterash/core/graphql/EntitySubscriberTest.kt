package ru.spliterash.core.graphql

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.reactivestreams.Subscription
import reactor.core.publisher.BaseSubscriber
import ru.spliterash.core.data.events.ChangeKind
import ru.spliterash.core.data.events.SubscriberLaggedException
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class EntitySubscriberTest {
    private fun event() = EntityEventValue(null, UUID.randomUUID(), ChangeKind.CREATED, Instant.EPOCH, 0)

    @Test
    fun `a subscriber that falls behind gets what is buffered and then an error, not a silent gap`() {
        val subscriber = EntitySubscriber("Tag", ChangeKind.entries.toSet(), null, emptySet(), true, 4) { true }
        val received = ArrayList<EntityEventValue>()
        val failure = AtomicReference<Throwable>()
        val ended = CountDownLatch(1)
        val client = object : BaseSubscriber<EntityEventValue>() {
            override fun hookOnSubscribe(subscription: Subscription) = Unit // reads nothing yet
            override fun hookOnNext(value: EntityEventValue) { received += value }
            override fun hookOnError(throwable: Throwable) { failure.set(throwable); ended.countDown() }
        }
        subscriber.events.subscribe(client)
        repeat(20) { subscriber.send(event()) }
        client.requestUnbounded()

        assertTrue(ended.await(5, TimeUnit.SECONDS))
        assertTrue(failure.get() is SubscriberLaggedException)
        assertTrue(received.size in 4..5, "received ${received.size}")
    }

    @Test
    fun `the resolver names the reason`() {
        val error = SubscriptionLagResolver().resolveException(SubscriberLaggedException("Tag")).block()!!.single()
        assertEquals(ApiErrorType.SUBSCRIPTION_LAGGED, error.errorType)
    }
}

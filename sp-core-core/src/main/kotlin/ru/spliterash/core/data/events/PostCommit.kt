package ru.spliterash.core.data.events

/** The way a domain case publishes an event for subscribers: `postCommit.publish("match.finished", data)`. */
class PostCommit(private val notifier: ChangeNotifier) {
    fun publish(topic: String, data: Any) = notifier.domainEvent(topic, data)
}

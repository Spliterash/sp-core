package ru.spliterash.core.data.events

/** Where a notification goes besides the local bus: nowhere ([LocalOnlyTransport]) or to the other instances (Redis). */
fun interface EventTransport {
    fun publish(notification: ChangeNotification)
}

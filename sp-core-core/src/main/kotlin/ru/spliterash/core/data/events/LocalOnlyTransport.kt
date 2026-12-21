package ru.spliterash.core.data.events

object LocalOnlyTransport : EventTransport {
    override fun publish(notification: ChangeNotification) = Unit
}

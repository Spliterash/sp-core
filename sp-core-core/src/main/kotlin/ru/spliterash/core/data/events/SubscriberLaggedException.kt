package ru.spliterash.core.data.events

/** Events were lost for a subscriber that did not keep up: it has to subscribe again and re-read what it follows. */
class SubscriberLaggedException(topic: String) : RuntimeException("The subscriber of '$topic' missed events: subscribe again and re-read the data", null, true, false)

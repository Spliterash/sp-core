package ru.spliterash.core.test

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** A [Clock] tests move by hand; every sp-core component that reads time takes the application `Clock` bean. */
class MutableClock(private val initial: Instant = Instant.parse("2026-01-01T00:00:00Z"), private val zone: ZoneId = ZoneOffset.UTC) : Clock() {
    @Volatile
    private var now: Instant = initial

    /** Sets the clock back to the instant it was created with. */
    fun reset() {
        now = initial
    }

    fun set(instant: Instant) {
        now = instant
    }

    fun advance(duration: Duration) {
        now = now.plus(duration)
    }

    override fun instant(): Instant = now

    override fun getZone(): ZoneId = zone

    override fun withZone(zone: ZoneId): Clock = MutableClock(now, zone).also { it.now = now }
}

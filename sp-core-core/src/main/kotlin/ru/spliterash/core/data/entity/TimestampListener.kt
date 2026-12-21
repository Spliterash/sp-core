package ru.spliterash.core.data.entity

import jakarta.persistence.PrePersist
import jakarta.persistence.PreUpdate
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit

/** Sets `createdAt` and `updatedAt` from the [Clock] bean (Hibernate creates the listener through Spring), at the precision of the column. */
class TimestampListener(private val clock: Clock) {
    @PrePersist
    fun onCreate(entity: BaseEntity) {
        val now = now()
        entity.createdAt = now
        entity.updatedAt = now
    }

    @PreUpdate
    fun onUpdate(entity: BaseEntity) {
        entity.updatedAt = now()
    }

    private fun now(): Instant = clock.instant().truncatedTo(ChronoUnit.MICROS)
}

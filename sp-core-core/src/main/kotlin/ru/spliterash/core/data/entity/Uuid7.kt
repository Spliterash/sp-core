package ru.spliterash.core.data.entity

import org.hibernate.id.uuid.UuidVersion7Strategy
import java.util.UUID

/** A time-ordered UUIDv7, the same generator the entity ids use. */
object Uuid7 {
    fun next(): UUID = UuidVersion7Strategy.INSTANCE.generateUuid(null)
}

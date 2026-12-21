package ru.spliterash.core.data.entity

import org.hibernate.engine.spi.SharedSessionContractImplementor
import org.hibernate.generator.BeforeExecutionGenerator
import org.hibernate.generator.EventType
import org.hibernate.generator.EventTypeSets
import org.hibernate.id.uuid.UuidVersion7Strategy
import java.util.EnumSet

/** Hibernate's own monotonic [UuidVersion7Strategy], used only when the entity has no id yet. */
class AssignedOrUuidV7Generator : BeforeExecutionGenerator {
    override fun generate(session: SharedSessionContractImplementor, owner: Any?, currentValue: Any?, eventType: EventType): Any =
        currentValue ?: UuidVersion7Strategy.INSTANCE.generateUuid(session)

    override fun getEventTypes(): EnumSet<EventType> = EventTypeSets.INSERT_ONLY

    override fun allowAssignedIdentifiers(): Boolean = true
}

package ru.spliterash.core.graphql.scheduled

import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import ru.spliterash.core.data.entity.BaseEntity
import java.time.Instant
import java.util.UUID

/** A mutation saved to run at [runAt] on behalf of its author; the table is in the static schema of sp-core. */
@Entity
class ScheduledOperation : BaseEntity() {
    lateinit var runAt: Instant
    lateinit var document: String
    var variables: String? = null

    @Enumerated(EnumType.STRING)
    var status: ScheduledOperationStatus = ScheduledOperationStatus.PENDING

    /** The author at the time of scheduling; the rights are loaded for this account when the operation runs. */
    var authorId: UUID? = null
    var errorCode: String? = null
    var errorMessage: String? = null
    var finishedAt: Instant? = null
}

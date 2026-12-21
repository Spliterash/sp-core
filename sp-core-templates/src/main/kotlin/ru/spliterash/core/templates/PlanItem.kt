package ru.spliterash.core.templates

import java.util.UUID

class PlanItem(
    val key: String,
    val type: String,
    val id: UUID?,
    val action: PlanAction,
    val reason: ConflictReason?,
    val occupantId: UUID?,
    val changes: List<FieldChange>,
)

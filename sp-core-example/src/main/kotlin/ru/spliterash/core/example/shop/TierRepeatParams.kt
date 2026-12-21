package ru.spliterash.core.example.shop

import ru.spliterash.core.annotations.EntityReference
import java.util.UUID

// region:tier-repeat-params
data class TierRepeatParams(
    @EntityReference(target = Shop::class) val shopId: UUID,
    val startLevel: Int,
    val period: Int,
    val endLevel: Int,
    val content: String,
)
// endregion:tier-repeat-params

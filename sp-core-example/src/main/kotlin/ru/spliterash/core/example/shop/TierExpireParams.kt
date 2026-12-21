package ru.spliterash.core.example.shop

import ru.spliterash.core.annotations.EntityReference
import java.util.UUID

// region:tier-expire-params
data class TierExpireParams(@EntityReference(target = Shop::class) val shopId: UUID, val levels: List<Int>, val content: String)
// endregion:tier-expire-params

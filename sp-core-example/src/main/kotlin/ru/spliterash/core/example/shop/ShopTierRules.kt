package ru.spliterash.core.example.shop

import org.springframework.stereotype.Component

// region:shop-tier-rules
@Component
class ShopTierRules : ru.spliterash.core.validation.Rules<ShopTier>({
    text(ShopTierPaths.content) { it.notBlank() }
})
// endregion:shop-tier-rules

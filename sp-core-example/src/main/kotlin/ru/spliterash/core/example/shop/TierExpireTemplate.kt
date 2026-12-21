package ru.spliterash.core.example.shop

import org.springframework.stereotype.Component
import ru.spliterash.core.annotations.Template
import ru.spliterash.core.templates.GraphBuilder
import ru.spliterash.core.templates.TemplateDefinition

// region:tier-expire-template
/** The listed levels with one content; it competes with `ShopTierRepeat` for the same places. */
@Component
@Template(name = "ShopTierExpire", revision = 1, generates = [ShopTier::class])
class TierExpireTemplate : TemplateDefinition<TierExpireParams, TierExpireSettings> {
    override fun defaultSettings() = TierExpireSettings()

    override fun GraphBuilder.desiredGraph(params: TierExpireParams, settings: TierExpireSettings) {
        for (level in params.levels) node<ShopTier>("level:$level") {
            matchBy(ShopTier::shop, ShopTier::level)
            set(ShopTier::shop, lookup(Shop::id to params.shopId))
            set(ShopTier::level, level)
            bind(ShopTier::content, TierExpireParams::content)
            bind(ShopTier::condition, TierExpireSettings::condition)
        }
    }
}
// endregion:tier-expire-template

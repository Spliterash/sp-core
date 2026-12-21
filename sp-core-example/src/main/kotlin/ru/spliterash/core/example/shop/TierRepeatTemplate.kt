package ru.spliterash.core.example.shop

import org.springframework.stereotype.Component
import ru.spliterash.core.annotations.Template
import ru.spliterash.core.annotations.Violation
import ru.spliterash.core.templates.GraphBuilder
import ru.spliterash.core.templates.TemplateDefinition

// region:tier-repeat-template
/** A level every `period` levels; `content` is the parameter of the instance, `condition` the setting of the template. */
@Component
@Template(name = "ShopTierRepeat", revision = 1, generates = [ShopTier::class])
class TierRepeatTemplate : TemplateDefinition<TierRepeatParams, TierRepeatSettings> {
    override fun defaultSettings() = TierRepeatSettings()

    override fun GraphBuilder.desiredGraph(params: TierRepeatParams, settings: TierRepeatSettings) {
        for (level in params.startLevel..params.endLevel step params.period) node<ShopTier>("level:$level") {
            matchBy(ShopTier::shop, ShopTier::level)
            set(ShopTier::shop, lookup(Shop::id to params.shopId))
            set(ShopTier::level, level)
            bind(ShopTier::content, TierRepeatParams::content)
            bind(ShopTier::condition, TierRepeatSettings::condition)
        }
    }

    override fun violations(params: TierRepeatParams) =
        if (params.period <= 0) listOf(Violation(listOf("period"), "positive", "the period must be positive")) else emptyList()
}
// endregion:tier-repeat-template

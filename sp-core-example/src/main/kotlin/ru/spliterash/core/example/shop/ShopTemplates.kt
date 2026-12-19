package ru.spliterash.core.example.shop

import jakarta.persistence.Embedded
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.ForeignKey
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import org.hibernate.envers.Audited
import org.hibernate.envers.RelationTargetAuditMode
import org.springframework.stereotype.Component
import ru.spliterash.core.annotations.Api
import ru.spliterash.core.annotations.ApiMutation
import ru.spliterash.core.annotations.EntityReference
import ru.spliterash.core.annotations.Input
import ru.spliterash.core.annotations.Template
import ru.spliterash.core.annotations.Templated
import ru.spliterash.core.annotations.Violation
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.templates.GraphBuilder
import ru.spliterash.core.templates.TemplateDefinition
import ru.spliterash.core.templates.TemplateLink
import java.util.UUID

// region:shop-tier
/** A level of a shop: what the templates `ShopTierRepeat` and `ShopTierExpire` generate. */
@Entity
@Audited
@Api(mutations = [ApiMutation.CREATE, ApiMutation.UPDATE, ApiMutation.DELETE], bulk = true)
@Templated
class ShopTier : BaseEntity() {
    @Input
    @Audited(targetAuditMode = RelationTargetAuditMode.NOT_AUDITED)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(foreignKey = ForeignKey(name = "fk_shop_tier_shop"))
    lateinit var shop: Shop

    @Input
    var level: Int = 0

    @Input
    var content: String = ""

    @Input
    var condition: String? = null

    @Embedded
    var templateLink = TemplateLink()
}

@Component
class ShopTierRules : ru.spliterash.core.validation.Rules<ShopTier>({
    text(ShopTier_.content) { it.notBlank() }
})

data class TierRepeatParams(
    @EntityReference(target = Shop::class) val shopId: UUID,
    val startLevel: Int,
    val period: Int,
    val endLevel: Int,
    val content: String,
)

data class TierRepeatSettings(val condition: String = "none")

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

data class TierExpireParams(@EntityReference(target = Shop::class) val shopId: UUID, val levels: List<Int>, val content: String)

data class TierExpireSettings(val condition: String = "expire")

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

data class ItemKitParams(val prefix: String, val count: Int)

data class ItemKitSettings(val weapon: String = "sword", val damage: Int = 10)

/** Items with a weapon meta; the weapon and its damage are settings of the template. */
@Component
@Template(name = "ShopItemKit", revision = 1, generates = [ShopItem::class])
class ItemKitTemplate : TemplateDefinition<ItemKitParams, ItemKitSettings> {
    override fun defaultSettings() = ItemKitSettings()

    override fun GraphBuilder.desiredGraph(params: ItemKitParams, settings: ItemKitSettings) {
        for (n in 1..params.count) node<ShopItem>("item:$n") {
            set(ShopItem::title, "${params.prefix} $n")
            meta<ShopItemWeaponMeta> {
                bind(ShopItemWeaponMeta::weapon, ItemKitSettings::weapon)
                bind(ShopItemWeaponMeta::damage, ItemKitSettings::damage)
            }
        }
    }
}
// endregion:shop-tier

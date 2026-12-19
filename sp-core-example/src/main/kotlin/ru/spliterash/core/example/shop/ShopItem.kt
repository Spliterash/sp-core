package ru.spliterash.core.example.shop

import jakarta.persistence.Embedded
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.ForeignKey
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import org.hibernate.envers.Audited
import ru.spliterash.core.annotations.Api
import ru.spliterash.core.annotations.ApiMutation
import ru.spliterash.core.annotations.Input
import ru.spliterash.core.annotations.Meta
import ru.spliterash.core.annotations.Templated
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.meta.MetaEntity
import ru.spliterash.core.templates.TemplateLink

/** An item of a shop; the weapon and the lifetime of it are metas: optional, typed, at most once each. */
@Entity
@Audited
@Api(mutations = [ApiMutation.CREATE, ApiMutation.UPDATE, ApiMutation.DELETE])
@Templated
class ShopItem : BaseEntity() {
    @Input
    lateinit var title: String

    @Embedded
    var templateLink = TemplateLink()
}

// region:shop-item-meta
@Entity
@Audited
@Meta(holder = ShopItem::class, mutations = true)
class ShopItemWeaponMeta : MetaEntity<ShopItem>() {
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(unique = true, foreignKey = ForeignKey(name = "fk_shop_item_weapon_meta_holder"))
    override lateinit var holder: ShopItem

    @Input
    lateinit var weapon: String

    @Input
    var damage: Int = 0
}

@Entity
@Audited
@Meta(holder = ShopItem::class, mutations = true)
class ShopItemExpireMeta : MetaEntity<ShopItem>() {
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(unique = true, foreignKey = ForeignKey(name = "fk_shop_item_expire_meta_holder"))
    override lateinit var holder: ShopItem

    @Input
    var days: Int = 30
}

/** Closed and without mutations: written by the application's own code, read only with `fields.errorMeta.read` on the purchase. */
@Entity
@Meta(holder = ShopPurchase::class, restricted = true)
class ShopPurchaseErrorMeta : MetaEntity<ShopPurchase>() {
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(unique = true, foreignKey = ForeignKey(name = "fk_shop_purchase_error_meta_holder"))
    override lateinit var holder: ShopPurchase

    lateinit var reason: String

    var reasonCode: Int = -1
}
// endregion:shop-item-meta

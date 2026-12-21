package ru.spliterash.core.example.shop

import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import org.hibernate.envers.Audited
import ru.spliterash.core.annotations.Input
import ru.spliterash.core.annotations.Meta
import ru.spliterash.core.meta.MetaEntity

// region:shop-item-weapon-meta
@Entity
@Audited
@Meta(holder = ShopItem::class, mutations = true)
class ShopItemWeaponMeta : MetaEntity<ShopItem>() {
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(unique = true)
    override lateinit var holder: ShopItem

    @Input
    lateinit var weapon: String

    @Input
    var damage: Int = 0
}
// endregion:shop-item-weapon-meta

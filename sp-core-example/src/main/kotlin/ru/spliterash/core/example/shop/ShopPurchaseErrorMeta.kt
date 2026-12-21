package ru.spliterash.core.example.shop

import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import ru.spliterash.core.annotations.Meta
import ru.spliterash.core.meta.MetaEntity

// region:shop-purchase-error-meta
/** Closed and without mutations: written by the application's own code, read only with `fields.errorMeta.read` on the purchase. */
@Entity
@Meta(holder = ShopPurchase::class, restricted = true)
class ShopPurchaseErrorMeta : MetaEntity<ShopPurchase>() {
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(unique = true)
    override lateinit var holder: ShopPurchase

    lateinit var reason: String

    var reasonCode: Int = -1
}
// endregion:shop-purchase-error-meta

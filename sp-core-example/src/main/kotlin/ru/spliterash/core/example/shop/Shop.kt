package ru.spliterash.core.example.shop

import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.ForeignKey
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import ru.spliterash.core.annotations.Api
import ru.spliterash.core.annotations.ApiMutation
import ru.spliterash.core.annotations.Connection
import ru.spliterash.core.annotations.Input
import ru.spliterash.core.annotations.Restricted
import ru.spliterash.core.annotations.Searchable
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.example.api.Account
import ru.spliterash.core.statemachine.StateHolder
import java.time.Instant

/** A shop: CRUD, filters and the global search over its name. */
@Entity
@Api(mutations = [ApiMutation.CREATE, ApiMutation.UPDATE, ApiMutation.DELETE])
@Searchable(fields = ["name"])
class Shop : BaseEntity() {
    @Input
    lateinit var name: String

    @Input
    var open: Boolean = true
}

enum class ShopPurchaseState { NEW, PAID, DELIVERED, CANCELLED }

/**
 * A purchase of a customer (not called ShopOrder: that is the sort input type of Shop). The state, its entry time and its deadline belong to the machine ([ShopPurchaseMachine]): they are in the
 * type, but not in the input. `note` is closed: only a role with `fields.note.read` sees it.
 */
@Entity
@Api(mutations = [ApiMutation.CREATE])
@Table(name = "shop_purchase")
class ShopPurchase : BaseEntity(), StateHolder<ShopPurchaseState> {
    @Input
    @Connection("sales")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(foreignKey = ForeignKey(name = "fk_shop_purchase_shop"))
    lateinit var shop: Shop

    @Input
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(foreignKey = ForeignKey(name = "fk_shop_purchase_customer"))
    lateinit var customer: Account

    @Input
    var total: Int = 0

    @Input
    @Restricted
    var note: String? = null

    @Enumerated(EnumType.STRING)
    override lateinit var state: ShopPurchaseState
    override lateinit var stateEnteredAt: Instant
    override var stateDeadline: Instant? = null
}

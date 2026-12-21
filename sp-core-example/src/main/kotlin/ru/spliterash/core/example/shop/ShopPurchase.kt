package ru.spliterash.core.example.shop

import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.ManyToOne
import ru.spliterash.core.annotations.Api
import ru.spliterash.core.annotations.ApiMutation
import ru.spliterash.core.annotations.Connection
import ru.spliterash.core.annotations.Input
import ru.spliterash.core.annotations.Restricted
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.example.api.Account
import ru.spliterash.core.statemachine.StateHolder
import java.time.Instant

/**
 * A purchase of a customer (not called ShopOrder: that is the sort input type of Shop). The state, its entry time and its deadline belong to the machine ([ShopPurchaseMachine]): they are in the
 * type, but not in the input. `note` is closed: only a role with `fields.note.read` sees it.
 */
@Entity
@Api(mutations = [ApiMutation.CREATE])
class ShopPurchase : BaseEntity(), StateHolder<ShopPurchaseState> {
    @Input
    @Connection("sales")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
        lateinit var shop: Shop

    @Input
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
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

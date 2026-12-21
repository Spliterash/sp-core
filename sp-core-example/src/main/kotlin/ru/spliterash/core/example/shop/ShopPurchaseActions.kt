package ru.spliterash.core.example.shop

import org.springframework.stereotype.Component
import ru.spliterash.core.annotations.Action
import ru.spliterash.core.annotations.EntityActions
import ru.spliterash.core.example.shop.ShopPurchaseState.*

/** The events as mutations: `payShopPurchase`, `deliverShopPurchase`, `touchShopPurchase`. A refused event is the `IllegalTransition` member of the result. */
@Component
class ShopPurchaseActions(private val machine: ShopPurchaseMachine) : EntityActions<ShopPurchase> {
    @Action
    fun pay(order: ShopPurchase): ShopPurchase = order.also { machine.fire(it, Pay) }

    @Action
    fun deliver(order: ShopPurchase): ShopPurchase = order.also { machine.fire(it, Deliver) }

    @Action
    fun touch(order: ShopPurchase): ShopPurchase = order.also { machine.fire(it, Touch) }
}

package ru.spliterash.core.example.shop

import org.springframework.stereotype.Component
import ru.spliterash.core.annotations.StateMachineOptions
import ru.spliterash.core.example.shop.ShopPurchaseState.*
import ru.spliterash.core.statemachine.StateMachine
import ru.spliterash.core.statemachine.StateTimeout
import kotlin.time.Duration.Companion.minutes

// region:shop-purchase-machine
/** NEW → PAID → DELIVERED; an order nobody pays or touches for half an hour is cancelled; every transition is journaled. */
@Component
@StateMachineOptions(log = true)
class ShopPurchaseMachine : StateMachine<ShopPurchase, ShopPurchaseState, ShopPurchaseEvent>() {
    override fun define() = machine {
        initial(NEW)
        terminal(DELIVERED, CANCELLED)
        on<Pay> {
            from(NEW).goto(PAID)
            from(PAID, DELIVERED).ignore()
        }
        on<Deliver> { from(PAID).goto(DELIVERED) }
        on<Touch> { from(NEW).ignore() }
        on<StateTimeout> { from(NEW).goto(CANCELLED) }
        timeout(NEW, after = 30.minutes, restartOn = listOf(Touch::class))
    }
}
// endregion:shop-order-machine

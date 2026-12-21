package ru.spliterash.core.example.shop

import ru.spliterash.core.example.shop.ShopPurchaseState.*
import ru.spliterash.core.statemachine.StateEvent

sealed interface ShopPurchaseEvent : StateEvent

package ru.spliterash.core.example.api

import org.springframework.stereotype.Component
import ru.spliterash.core.annotations.Action
import ru.spliterash.core.annotations.EntityActions
import ru.spliterash.core.annotations.ValidationFailedException
import ru.spliterash.core.annotations.Violation

@Component
class ProductActions : EntityActions<CatalogProduct> {
    /** Lowers the price by [percent] percent. */
    @Action
    fun discount(product: CatalogProduct, percent: Int): CatalogProduct {
        if (percent !in 1..99) throw ValidationFailedException(listOf(Violation(listOf("percent"), "range", "percent must be between 1 and 99")))
        product.price = product.price * (100 - percent) / 100
        return product
    }
}

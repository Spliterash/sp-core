package ru.spliterash.core.example.api

import org.springframework.stereotype.Component
import ru.spliterash.core.annotations.CrudHooks

@Component
class CatalogProductHooks : CrudHooks<CatalogProduct, CatalogProductSnapshot> {
    override fun beforeCreate(entity: CatalogProduct) = check(entity)

    override fun beforeUpdate(entity: CatalogProduct, before: CatalogProductSnapshot) = check(entity)

    private fun check(product: CatalogProduct) {
        if (product.category.name == "frozen") throw CategoryFrozenException(product.category.name)
    }
}

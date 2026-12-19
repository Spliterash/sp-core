package ru.spliterash.core.example.api

import org.springframework.stereotype.Component
import ru.spliterash.core.annotations.CrudHooks
import ru.spliterash.core.annotations.DomainErrorException
import ru.spliterash.core.validation.Rules

@Component
class ProductCategoryRules : Rules<ProductCategory>({
    text(ProductCategory_.name) { it.notBlank().lessThanOrEqual(100) }
    int(ProductCategory_.position) { it.greaterThanOrEqual(0) }
})

@Component
class CatalogProductRules : Rules<CatalogProduct>({
    text(CatalogProduct_.title) { it.notBlank().lessThanOrEqual(200) }
    int(CatalogProduct_.price) { it.greaterThanOrEqual(0) }
})

/** Domain error of the product hooks: code `CATEGORY_FROZEN`, type `CategoryFrozen`. */
class CategoryFrozenException(val category: String) : DomainErrorException("Category $category does not accept products")

@Component
class CatalogProductHooks : CrudHooks<CatalogProduct, CatalogProductSnapshot> {
    override fun beforeCreate(entity: CatalogProduct) = check(entity)

    override fun beforeUpdate(entity: CatalogProduct, before: CatalogProductSnapshot) = check(entity)

    private fun check(product: CatalogProduct) {
        if (product.category.name == "frozen") throw CategoryFrozenException(product.category.name)
    }
}

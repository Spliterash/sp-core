package ru.spliterash.core.example.api

import ru.spliterash.core.annotations.ApiQuery
import jakarta.persistence.EntityManager
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.graphql.data.method.annotation.SchemaMapping
import org.springframework.stereotype.Controller
import org.springframework.transaction.annotation.Transactional

/** Handwritten fields next to the generated API: the build reads their types and nullability from the Kotlin signatures. */
@Controller
class CatalogMappings(private val entityManager: EntityManager) {
    /** The price in the units of a currency with two decimals: `1250` is `"12.50"`. */
    @SchemaMapping(typeName = "Product", field = "priceLabel")
    fun priceLabel(product: CatalogProduct): String = "%d.%02d".format(product.price / 100, product.price % 100)

    /** How many products cost more than [price]; `null` when no price is given. */
    @QueryMapping
    @Transactional(readOnly = true)
    fun productsPricedAbove(@Argument price: Int?): Long? =
        price?.let {
            val cb = entityManager.criteriaBuilder
            val query = cb.createQuery(Long::class.javaObjectType)
            val root = query.from(CatalogProduct::class.java)
            entityManager.createQuery(query.select(cb.count(root)).where(cb.gt(root.get<Int>("price"), it))).singleResult
        }

    /** The highest price of the catalog; needs `Product.queries.highestPrice`. */
    @QueryMapping
    @ApiQuery(CatalogProduct::class, "highestPrice")
    @Transactional(readOnly = true)
    fun highestProductPrice(): Int? {
        val cb = entityManager.criteriaBuilder
        val query = cb.createQuery(Int::class.javaObjectType)
        return entityManager.createQuery(query.select(cb.max(query.from(CatalogProduct::class.java).get("price")))).singleResult
    }
}

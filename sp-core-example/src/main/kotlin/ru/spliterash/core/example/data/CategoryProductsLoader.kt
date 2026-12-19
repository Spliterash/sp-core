package ru.spliterash.core.example.data

import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/**
 * The batch function of a DataLoader: every batch is its own short read-only transaction, so no connection is held
 * while the resolvers around it do anything else.
 */
@Component
class CategoryProductsLoader(private val queries: ProductQueries) {
    @Transactional(readOnly = true)
    fun load(categoryIds: Set<UUID>): Map<UUID, List<Product>> = queries.newestPerCategory(categoryIds)
}

package ru.spliterash.core.example.data

import jakarta.persistence.EntityManager
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import ru.spliterash.core.data.query.WindowQueries
import ru.spliterash.core.data.query.get
import ru.spliterash.core.data.query.jsonValue
import ru.spliterash.core.data.query.search
import ru.spliterash.core.data.query.searchRank
import java.util.UUID

@Component
class ProductQueries(private val entityManager: EntityManager, private val windows: WindowQueries) {
    /** Fuzzy search by title: typos and parts of words match, the best match comes first. */
    @Transactional(readOnly = true)
    fun search(text: String): List<Product> {
        val builder = entityManager.criteriaBuilder
        val query = builder.createQuery(Product::class.java)
        val product = query.from(Product::class.java)
        query.select(product).where(builder.search(product.get(Product::title), text))
            .orderBy(builder.desc(builder.searchRank(product.get(Product::title), text)))
        return entityManager.createQuery(query).resultList
    }

    /** Sales grouped by a JSON dimension; sales without the key are the `null` group. */
    @Transactional(readOnly = true)
    fun salesByWeapon(): Map<String?, Number> {
        val builder = entityManager.criteriaBuilder
        val query = builder.createTupleQuery()
        val sale = query.from(Sale::class.java)
        val weapon = builder.jsonValue(sale.get(Sale::dims), "$.weapon", String::class.java)
        query.multiselect(weapon, builder.sum(sale.get(Sale::amount))).groupBy(weapon)
        return entityManager.createQuery(query).resultList.associate { it.get(0, String::class.java) to it.get(1, Number::class.java) }
    }

    /** The three newest products of each category in one statement, however many categories there are. */
    @Transactional(readOnly = true)
    fun newestPerCategory(categoryIds: Collection<UUID>): Map<UUID, List<Product>> =
        windows.firstPerParent(Product::class.java, "category", categoryIds, orderBy = "createdAt", limit = 3, descending = true)

    /** How many products each category has; a category without products is 0. */
    @Transactional(readOnly = true)
    fun countPerCategory(categoryIds: Collection<UUID>): Map<UUID, Long> =
        windows.countPerParent(Product::class.java, "category", categoryIds)
}

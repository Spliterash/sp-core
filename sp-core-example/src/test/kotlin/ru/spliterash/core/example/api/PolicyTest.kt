package ru.spliterash.core.example.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import ru.spliterash.core.security.policy.AccessPolicy.Access
import java.time.Duration
import java.time.Instant

class PolicyTest : ApiTest() {
    @Test
    fun `a denied action is FORBIDDEN and the function is not called`() {
        val product = newProductId()
        policy.denyAction("Product.discount")
        val result = graphql.execute("mutation { discountProduct(id: \"$product\", percent: 50, expectedVersion: 0) { __typename } }")
        assertThat(result.classification).isEqualTo("FORBIDDEN")
        policy.reset()
        assertThat(graphql.execute("{ product(id: \"$product\") { price version } }").get("product.version")).isEqualTo(0)
    }

    @Test
    fun `a denied update is FORBIDDEN, an allowed create still works`() {
        val id = category("guarded")
        policy.deny("ProductCategory", "update")
        val result = graphql.execute("mutation { updateProductCategory(id: \"$id\", expectedVersion: 0, input: { position: 5 }) { __typename } }")
        assertThat(result.classification).isEqualTo("FORBIDDEN")
        assertThat(category("other")).isNotBlank()
    }

    @Test
    fun `a type the caller cannot read is absent from the search`() {
        seed { newCategory("dragons", 1) }
        policy.read("ProductCategory", Access.None)
        assertThat(graphql.execute("{ search(query: \"dragon\") { type } }").get("search") as List<*>).isEmpty()
    }

    @Test
    fun `a right revoked after scheduling fails the operation with FORBIDDEN`() {
        val document = "mutation { createProductCategory(input: { name: \"late\" }) { __typename } }"
        val scheduled = graphql.execute(
            "mutation(\$at: Instant!, \$doc: String!) { scheduleOperation(runAt: \$at, document: \$doc) { ... on ScheduledOperation { id } } }",
            mapOf("at" to Instant.now().plus(Duration.ofSeconds(2)).toString(), "doc" to document),
        )
        val id = scheduled.get("scheduleOperation.id") as String
        policy.deny("ProductCategory", "create")
        val deadline = System.currentTimeMillis() + 20_000
        var row: jakarta.persistence.Tuple? = null
        while (System.currentTimeMillis() < deadline) {
            row = seed { em.createQuery("select s.status, s.errorCode from ScheduledOperation s where s.id = :id", jakarta.persistence.Tuple::class.java).setParameter("id", java.util.UUID.fromString(id)).singleResult }
            if (row.get(0).toString() != "PENDING") break
            Thread.sleep(200)
        }
        assertThat(row!!.get(0).toString()).isEqualTo("FAILED")
        assertThat(row.get(1)).isEqualTo("FORBIDDEN")
        policy.reset()
        assertThat(graphql.execute("{ productCategories { totalCount } }").get("productCategories.totalCount")).isEqualTo(0)
    }

    private fun newProductId(): String = seed { newProduct("sale", 100, newCategory("c")).id.toString() }
}

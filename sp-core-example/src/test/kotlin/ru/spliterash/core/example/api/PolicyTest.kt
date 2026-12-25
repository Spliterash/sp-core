package ru.spliterash.core.example.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class PolicyTest : ApiTest() {
    @Test
    fun `an action without the grant is FORBIDDEN with the permission, and the function is not called`() {
        val product = newProductId()
        val (_, user) = account("default")
        val result = user.execute("mutation { discountProduct(input: { id: \"$product\", percent: 50, expectedVersion: 0 }) { __typename } }")
        assertThat(result.classification).isEqualTo("FORBIDDEN")
        assertThat(result.extension("permission")).isEqualTo("Product.actions.discount")
        assertThat(graphql.execute("{ product(id: \"$product\") { price version } }").get("product.version")).isEqualTo(0)
    }

    @Test
    fun `an action granted under a condition runs on the rows that satisfy it`() {
        val expensive = seed { newProduct("big", 200, newCategory("c1")).id.toString() }
        val cheap = seed { newProduct("small", 50, newCategory("c2")).id.toString() }
        val (_, merchant) = account("merchant")
        val ok = merchant.execute("mutation { discountProduct(input: { id: \"$expensive\", percent: 50, expectedVersion: 0 }) { __typename ... on Product { price } } }")
        assertThat(ok.get("discountProduct.price")).isEqualTo(100)
        val denied = merchant.execute("mutation { discountProduct(input: { id: \"$cheap\", percent: 50, expectedVersion: 0 }) { __typename } }")
        assertThat(denied.classification).isEqualTo("FORBIDDEN")
        assertThat(graphql.execute("{ product(id: \"$cheap\") { price } }").get("product.price")).isEqualTo(50)
    }

    @Test
    fun `a global action without the grant is FORBIDDEN`() {
        val (_, user) = account("default")
        val result = user.execute("mutation { chargeWallet(input: { id: \"${java.util.UUID.randomUUID()}\", amount: 1 }) { __typename } }")
        assertThat(result.classification).isEqualTo("FORBIDDEN")
        assertThat(result.extension("permission")).isEqualTo("global.chargeWallet")
    }

    @Test
    fun `history needs its own grant`() {
        val id = category("audited")
        val (_, user) = account("default")
        val denied = user.execute("{ productCategory(id: \"$id\") { name history { revision } } }")
        assertThat(denied.classification).isEqualTo("FORBIDDEN")
        assertThat(denied.extension("permission")).isEqualTo("ProductCategory.history")
        val (_, moderator) = account("moderator")
        assertThat(moderator.execute("{ productCategory(id: \"$id\") { history { kind } } }").get("productCategory.history.0.kind")).isEqualTo("CREATED")
    }

    @Test
    fun `an update without the grant is FORBIDDEN and an anonymous caller is UNAUTHORIZED`() {
        val id = category("guarded")
        val (_, user) = account("default")
        val forbidden = user.execute("mutation { updateProductCategory(id: \"$id\", expectedVersion: 0, input: { position: 5 }) { __typename } }")
        assertThat(forbidden.classification).isEqualTo("FORBIDDEN")
        assertThat(forbidden.extension("permission")).isEqualTo("ProductCategory.update")
        val anon = anonymous.execute("mutation { updateProductCategory(id: \"$id\", expectedVersion: 0, input: { position: 5 }) { __typename } }")
        assertThat(anon.classification).isEqualTo("UNAUTHORIZED")
        assertThat(graphql.execute("{ productCategory(id: \"$id\") { position version } }").get("productCategory.version")).isEqualTo(0)
    }

    @Test
    fun `a row the caller cannot read is absent from the search`() {
        seed { newCategory("dragons", 1); newCategory("dragonfly", -1) }
        val result = anonymous.execute("{ search(query: \"dragon\") { title } }")
        assertThat(result.errors).isEmpty()
        assertThat((result.get("search") as List<*>).map { (it as Map<*, *>)["title"] }).containsExactly("dragons")
        assertThat((graphql.execute("{ search(query: \"dragon\") { title } }").get("search") as List<*>)).hasSize(2)
    }

    @Test
    fun `without the list right records are read by id only and are absent from the search`() {
        val id = seed { ru.spliterash.core.example.shop.Shop().also { it.name = "dragons"; em.persist(it) }.id }
        val (_, bargain) = account("bargain")
        val byId = bargain.execute("{ shops(filter: { id: { in: [\"$id\"] } }) { totalCount nodes { name } } }")
        assertThat(byId.errors).isEmpty()
        assertThat(byId.get("shops.nodes.0.name")).isEqualTo("dragons")
        for (wide in listOf("", "(filter: { name: { eq: \"dragons\" } })", "(filter: { or: [{ id: { eq: \"$id\" } }, { open: { eq: true } }] })", "(filter: { not: { id: { eq: \"$id\" } } })")) {
            val refused = bargain.execute("{ shops$wide { totalCount } }")
            assertThat(refused.classification).describedAs(wide).isEqualTo("FORBIDDEN")
            assertThat(refused.extension("permission")).isEqualTo("Shop.list")
        }
        assertThat(bargain.execute("{ search(query: \"dragon\") { title } }").get("search") as List<*>).isEmpty()
    }

    @Test
    fun `a role taken away after scheduling fails the operation with FORBIDDEN`() {
        val document = "mutation { createProductCategory(input: { name: \"late\" }) { __typename } }"
        val scheduled = graphql.execute(
            "mutation(\$at: Instant!, \$doc: String!) { scheduleOperation(input: { runAt: \$at, document: \$doc }) { ... on ScheduledOperation { id } } }",
            mapOf("at" to Instant.now().plus(Duration.ofSeconds(2)).toString(), "doc" to document),
        )
        val id = scheduled.get("scheduleOperation.id") as String
        roles.roles[ADMIN] = setOf("default")
        val deadline = System.currentTimeMillis() + 20_000
        var row: jakarta.persistence.Tuple? = null
        while (System.currentTimeMillis() < deadline) {
            row = seed { em.createQuery("select s.status, s.errorCode from ScheduledOperation s where s.id = :id", jakarta.persistence.Tuple::class.java).setParameter("id", java.util.UUID.fromString(id)).singleResult }
            if (row.get(0).toString() !in setOf("PENDING", "RUNNING")) break
            Thread.sleep(200)
        }
        assertThat(row!!.get(0).toString()).isEqualTo("FAILED")
        assertThat(row.get(1)).isEqualTo("FORBIDDEN")
        roles.roles[ADMIN] = setOf("admin")
        assertThat(graphql.execute("{ productCategories { totalCount } }").get("productCategories.totalCount")).isEqualTo(0)
    }

    private fun newProductId(): String = seed { newProduct("sale", 100, newCategory("c")).id.toString() }
}

package ru.spliterash.core.example.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** Fields written by hand with @SchemaMapping / @QueryMapping are in the schema the build generated from their signatures. */
class MappingTest : ApiTest() {
    @Test
    fun `a handwritten field and query work next to the generated ones`() {
        seed { val c = newCategory("c"); newProduct("a", 1250, c); newProduct("b", 50, c) }
        val r = graphql.execute("{ products(orderBy: [{ price: ASC }]) { nodes { priceLabel } } above: productsPricedAbove(price: 100) none: productsPricedAbove }")
        assertThat(r.errors).describedAs(r.toString()).isEmpty()
        assertThat(r.get("products.nodes.0.priceLabel")).isEqualTo("0.50")
        assertThat(r.get("products.nodes.1.priceLabel")).isEqualTo("12.50")
        assertThat(r.get("above")).isEqualTo(1L)
        assertThat(r.get("none")).isNull()
    }

    @Test
    fun `the permission of an ApiQuery function is checked without a line in the function`() {
        seed { newProduct("a", 1250, newCategory("c")) }
        val query = "{ highestProductPrice }"
        assertThat(account("merchant").second.execute(query).get("highestProductPrice")).isEqualTo(1250)
        val refused = account("customer").second.execute(query)
        assertThat(refused.classification).isEqualTo("FORBIDDEN")
        assertThat(anonymous.execute(query).classification).isEqualTo("UNAUTHORIZED")
    }
}

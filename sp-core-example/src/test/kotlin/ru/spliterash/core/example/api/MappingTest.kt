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
}

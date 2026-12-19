package ru.spliterash.core.example.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import ru.spliterash.core.security.policy.AccessPolicy.Access
import ru.spliterash.core.test.assertSql

/** The to-one reference of a list is fetch-joined whatever the read right of its target is; the right decides what is shown. */
class ReferenceAccessTest : ApiTest() {
    private val document = "{ products(orderBy: [{ price: ASC }]) { nodes { title category { name } } } }"

    private fun seedProducts() = seed {
        val open = newCategory("open")
        val secret = newCategory("secret")
        newProduct("a", 1, open)
        newProduct("b", 2, secret)
        newProduct("c", 3, open)
    }

    @Test
    fun `an unconditional right joins the target in the one statement`() {
        seedProducts()
        val result = assertSql(1) { graphql.execute(document) }
        assertThat(result.errors).isEmpty()
        assertThat((0..2).map { result.get("products.nodes.$it.category.name") }).containsExactly("open", "secret", "open")
    }

    @Test
    fun `a conditional right is checked on every row, the failing ones are FORBIDDEN and the SQL does not grow`() {
        seedProducts()
        policy.read("ProductCategory", Access.Conditional { (it as ProductCategory).name != "secret" })
        val result = assertSql(1) { graphql.execute(document) }
        assertThat(result.get("products.nodes.0.category.name")).isEqualTo("open")
        assertThat(result.get("products.nodes.1.category")).isNull()
        assertThat(result.get("products.nodes.1.title")).isEqualTo("b")
        assertThat(result.get("products.nodes.2.category.name")).isEqualTo("open")
        assertThat(result.errors).hasSize(1)
        assertThat(result.errors.single()["path"]).isEqualTo(listOf("products", "nodes", 1, "category"))
        assertThat(result.classification).isEqualTo("FORBIDDEN")
    }

    @Test
    fun `no right is FORBIDDEN for every row, and a bare id needs no right`() {
        seedProducts()
        policy.read("ProductCategory", Access.None)
        val result = graphql.execute(document)
        assertThat(result.errors).hasSize(3)
        assertThat(result.classification).isEqualTo("FORBIDDEN")
        assertThat(result.get("products.nodes.0.title")).isEqualTo("a")
        assertThat(graphql.execute("{ products { nodes { category { id } } } }").errors).isEmpty()
    }
}

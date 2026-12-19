package ru.spliterash.core.example.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import ru.spliterash.core.test.assertSql

/** The to-one reference of a list is fetch-joined whatever the read right of its target is; the right decides what is shown. */
class ReferenceAccessTest : ApiTest() {
    private val document = "{ products(orderBy: [{ price: ASC }]) { nodes { title category { name } } } }"

    private val merchant get() = account("merchant").second

    private fun seedProducts() = seed {
        val open = newCategory("open")
        val secret = newCategory("secret", -1)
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
        val result = assertSql(1) { merchant.execute(document) }
        assertThat(result.get("products.nodes.0.category.name")).isEqualTo("open")
        assertThat(result.get("products.nodes.1.category")).isNull()
        assertThat(result.get("products.nodes.1.title")).isEqualTo("b")
        assertThat(result.get("products.nodes.2.category.name")).isEqualTo("open")
        assertThat(result.errors).hasSize(1)
        assertThat(result.errors.single()["path"]).isEqualTo(listOf("products", "nodes", 1, "category"))
        assertThat(result.classification).isEqualTo("FORBIDDEN")
        assertThat(result.extension("permission")).isEqualTo("ProductCategory.read")
    }

    @Test
    fun `a bare id needs no right and does not load the target`() {
        seedProducts()
        val result = assertSql(1) { merchant.execute("{ products { nodes { category { id } } } }") }
        assertThat(result.errors).isEmpty()
    }

    @Test
    fun `a filter through a reference needs an unconditional read of the target, an id needs none`() {
        val open = seed { newCategory("open").also { newProduct("a", 1, it) } }.id.toString()
        val byName = merchant.execute("{ products(filter: { category: { name: { eq: \"open\" } } }) { totalCount } }")
        assertThat(byName.classification).isEqualTo("FORBIDDEN")
        assertThat(byName.extension("permission")).isEqualTo("ProductCategory.read")
        val byId = merchant.execute("{ products(filter: { category: { id: { eq: \"$open\" } } }) { totalCount } }")
        assertThat(byId.errors).isEmpty()
        assertThat(byId.get("products.totalCount")).isEqualTo(1)
        assertThat(graphql.execute("{ products(filter: { category: { name: { eq: \"open\" } } }) { totalCount } }").get("products.totalCount")).isEqualTo(1)
    }

    @Test
    fun `a reference to a row the caller cannot read in an input is refused like an unknown id`() {
        val secret = seed { newCategory("secret", -1) }.id.toString()
        val (_, merchant) = account("merchant")
        val create = "mutation(\$c: ID!) { createProduct(input: { title: \"t\", price: 1, categoryId: \$c }) { __typename ... on ValidationFailed { violations { path code } } } }"
        val hidden = merchant.execute(create, mapOf("c" to secret))
        val unknown = merchant.execute(create, mapOf("c" to java.util.UUID.randomUUID().toString()))
        assertThat(hidden.get("createProduct.__typename")).isEqualTo(unknown.get("createProduct.__typename"))
        assertThat(hidden.get("createProduct.violations")).isEqualTo(unknown.get("createProduct.violations"))
        assertThat(graphql.execute("{ products { totalCount } }").get("products.totalCount")).isEqualTo(0)
    }
}

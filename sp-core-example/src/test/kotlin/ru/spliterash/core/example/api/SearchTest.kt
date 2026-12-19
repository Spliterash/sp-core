package ru.spliterash.core.example.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import ru.spliterash.core.test.assertSql

class SearchTest : ApiTest() {
    @Test
    fun `one statement finds matches across types, typos included, best first`() {
        seed {
            newCategory("dragons", 1)
            newCategory("tools", 2)
            newProduct("dragon sword", 10, newCategory("weapons", 3))
        }
        val document = "{ search(query: \"dragom\") { type score title } }"
        val result = assertSql(1) { graphql.execute(document) }
        assertThat(result.errors).isEmpty()
        val hits = result.get("search") as List<*>
        assertThat(hits.map { (it as Map<*, *>)["type"] }).contains("ProductCategory")
        assertThat(hits.map { (it as Map<*, *>)["title"] }).contains("dragons").doesNotContain("tools")
        val scores = hits.map { (it as Map<*, *>)["score"] as Double }
        assertThat(scores).isSortedAccordingTo(Comparator.reverseOrder())
    }

    @Test
    fun `the types argument narrows the search and the entity is loaded in one more statement`() {
        seed { newCategory("dragons", 1); newCategory("dragon eggs", 2) }
        val result = assertSql(2) {
            graphql.execute("{ search(query: \"dragon\", types: [ProductCategory]) { id entity { __typename ... on ProductCategory { name } } } }")
        }
        val hits = result.get("search") as List<*>
        assertThat(hits).hasSize(2)
        assertThat(result.get("search.0.entity.__typename")).isEqualTo("ProductCategory")
    }

    @Test
    fun `the static SQL of the build creates the trigram index of a searchable field`() {
        val definition = seed { em.createNativeQuery("select indexdef from pg_indexes where indexname = 'product_category_name_trgm_idx'").singleResult as String }
        assertThat(definition).contains("USING gin").contains("gin_trgm_ops")
    }

    @Test
    fun `a field search with a typo lists the closest first`() {
        seed { newCategory("dragom", 1); newCategory("dragon", 2); newCategory("tools", 3) }
        val result = graphql.execute("{ productCategories(filter: { name: { search: \"dragon\" } }) { nodes { name } } }")
        assertThat((result.get("productCategories.nodes") as List<*>).map { (it as Map<*, *>)["name"] }).containsExactly("dragon", "dragom")
    }

    @Test
    fun `a field search filter uses the same similarity`() {
        seed { newCategory("dragons", 1); newCategory("tools", 2) }
        val result = graphql.execute("{ productCategories(filter: { name: { search: \"dragom\" } }) { nodes { name } } }")
        assertThat(result.get("productCategories.nodes.0.name")).isEqualTo("dragons")
        assertThat(result.get("productCategories.nodes") as List<*>).hasSize(1)
    }
}

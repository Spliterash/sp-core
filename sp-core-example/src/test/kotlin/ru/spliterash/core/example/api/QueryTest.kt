package ru.spliterash.core.example.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import ru.spliterash.core.test.assertSql

class QueryTest : ApiTest() {
    @Test
    fun `an unknown id is null without an error`() {
        val result = graphql.execute("{ productCategory(id: \"00000000-0000-0000-0000-000000000000\") { id } }")
        assertThat(result.errors).isEmpty()
        assertThat(result.get("productCategory")).isNull()
    }

    @Test
    fun `filters reach through references and like treats percent as a character`() {
        seed {
            val cases = newCategory("cases", 1)
            val knives = newCategory("knives", 2)
            newProduct("cheap case", 50, cases)
            newProduct("fancy case", 150, cases)
            newProduct("100% knife", 300, knives)
            newProduct("100 knife", 310, knives)
        }
        val nested = graphql.execute("{ products(filter: { category: { name: { eq: \"cases\" } }, price: { ge: 100 } }) { nodes { title } } }")
        assertThat(nested.get("products.nodes.0.title")).isEqualTo("fancy case")
        assertThat((nested.get("products.nodes") as List<*>)).hasSize(1)

        val like = graphql.execute("{ products(filter: { title: { like: \"0% K\" } }) { nodes { title } } }")
        assertThat((like.get("products.nodes") as List<*>).map { (it as Map<*, *>)["title"] }).containsExactly("100% knife")
    }

    @Test
    fun `ordering by a reference then by a field, with id as the last key`() {
        seed {
            val b = newCategory("b", 2)
            val a = newCategory("a", 1)
            newProduct("b-cheap", 10, b)
            newProduct("a-cheap", 10, a)
            newProduct("a-dear", 90, a)
        }
        val result = graphql.execute("{ products(orderBy: [{ category: { position: ASC } }, { price: DESC }]) { nodes { title } } }")
        assertThat((result.get("products.nodes") as List<*>).map { (it as Map<*, *>)["title"] }).containsExactly("a-dear", "a-cheap", "b-cheap")
    }

    @Test
    fun `keyset pages do not shift when a record is inserted and walk backwards`() {
        seed {
            val c = newCategory("pages")
            (1..5).forEach { newProduct("p$it", it * 10, c) }
        }
        val first = graphql.execute("{ products(first: 2, orderBy: [{ price: ASC }]) { nodes { title } pageInfo { endCursor hasNextPage } } }")
        assertThat((first.get("products.nodes") as List<*>).map { (it as Map<*, *>)["title"] }).containsExactly("p1", "p2")
        assertThat(first.get("products.pageInfo.hasNextPage")).isEqualTo(true)
        seed { newProduct("p0", 5, em.createQuery("select c from ProductCategory c", ProductCategory::class.java).resultList.first()) }
        val cursor = first.get("products.pageInfo.endCursor") as String
        val second = graphql.execute("{ products(first: 2, after: \"$cursor\", orderBy: [{ price: ASC }]) { nodes { title } pageInfo { startCursor hasNextPage } } }")
        assertThat((second.get("products.nodes") as List<*>).map { (it as Map<*, *>)["title"] }).containsExactly("p3", "p4")

        val startCursor = second.get("products.pageInfo.startCursor") as String
        val back = graphql.execute("{ products(last: 2, before: \"$startCursor\", orderBy: [{ price: ASC }]) { nodes { title } } }")
        assertThat((back.get("products.nodes") as List<*>).map { (it as Map<*, *>)["title"] }).containsExactly("p1", "p2")
    }

    @Test
    fun `null sort keys are visited exactly once`() {
        seed {
            val c = newCategory("nulls")
            val pack = RewardPack().also { it.name = "pack"; it.content = emptyList(); em.persist(it) }
            newProduct("with-pack-1", 1, c, pack)
            newProduct("no-pack-1", 2, c)
            newProduct("no-pack-2", 3, c)
        }
        val seen = ArrayList<String>()
        var after: String? = null
        do {
            val page = graphql.execute("query(\$a: String) { products(first: 1, after: \$a, orderBy: [{ pack: { name: ASC } }]) { nodes { title } pageInfo { endCursor hasNextPage } } }", mapOf("a" to after))
            seen += (page.get("products.nodes") as List<*>).map { (it as Map<*, *>)["title"] as String }
            after = page.get("products.pageInfo.endCursor") as String?
        } while (page.get("products.pageInfo.hasNextPage") == true)
        assertThat(seen).containsExactlyInAnyOrder("with-pack-1", "no-pack-1", "no-pack-2")
        assertThat(seen.toSet()).hasSize(3)
    }

    @Test
    fun `a cursor of another sorting and mixed pagination arguments are rejected`() {
        seed { val c = newCategory("c"); newProduct("x", 1, c); newProduct("y", 2, c) }
        val cursor = graphql.execute("{ products(first: 1, orderBy: [{ title: ASC }]) { pageInfo { endCursor } } }").get("products.pageInfo.endCursor") as String
        val wrong = graphql.execute("{ products(first: 1, after: \"$cursor\", orderBy: [{ price: ASC }]) { nodes { id } } }")
        assertThat(wrong.classification).isEqualTo("INVALID_CURSOR")
        val mixed = graphql.execute("{ products(first: 1, offset: 1) { nodes { id } } }")
        assertThat(mixed.classification).isEqualTo("BAD_REQUEST")
        val huge = graphql.execute("{ products(first: 1001) { nodes { id } } }")
        assertThat(huge.classification).isEqualTo("BAD_REQUEST")
    }

    @Test
    fun `only totalCount is one count statement`() {
        seed { val c = newCategory("count"); newProduct("x", 1, c); newProduct("y", 2, c) }
        val result = assertSql(1) { graphql.execute("{ products { totalCount } }") }
        assertThat(result.get("products.totalCount")).isEqualTo(2)
    }

    @Test
    fun `a hundred categories with their top products take two statements`() {
        seed {
            (1..100).forEach { n ->
                val c = newCategory("cat$n", n)
                (1..4).forEach { p -> newProduct("c$n-p$p", p * 10, c) }
            }
        }
        val result = assertSql(2) {
            graphql.execute("{ productCategories(first: 100, orderBy: [{ position: ASC }]) { nodes { name products(first: 3, orderBy: [{ price: DESC }]) { nodes { title price } } } } }")
        }
        assertThat(result.errors).isEmpty()
        assertThat(result.get("productCategories.nodes.0.products.nodes.0.price")).isEqualTo(40)
        assertThat((result.get("productCategories.nodes.99.products.nodes") as List<*>)).hasSize(3)
    }

    @Test
    fun `selecting fields of a reference is one join and only its id is free`() {
        seed { val c = newCategory("joined"); newProduct("x", 1, c) }
        val joined = assertSql(1) { graphql.execute("{ products { nodes { title category { name } } } }") }
        assertThat(joined.get("products.nodes.0.category.name")).isEqualTo("joined")
        val idOnly = assertSql(1) { graphql.execute("{ products { nodes { title category { id } } } }") }
        assertThat(idOnly.get("products.nodes.0.category.id")).isNotNull()
    }
}

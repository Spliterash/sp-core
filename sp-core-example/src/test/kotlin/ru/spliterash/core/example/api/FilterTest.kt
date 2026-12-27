package ru.spliterash.core.example.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Every operation of the filters on PostgreSQL, the escaping of patterns and a custom operation declared with @ApiFilterOperation. */
class FilterTest : ApiTest() {
    @BeforeEach
    fun products() {
        seed {
            val c = newCategory("c")
            newProduct("Alpha", 50, c)
            newProduct("delta", 75, c)
            newProduct("beta_1", 100, c)
            newProduct("Gamma%", 150, c)
        }
    }

    private fun titles(filter: String): List<String> {
        val r = graphql.execute("{ products(filter: $filter, orderBy: [{ price: ASC }]) { nodes { title } } }")
        assertThat(r.errors).describedAs(r.toString()).isEmpty()
        return (r.get("products.nodes") as List<*>).map { (it as Map<*, *>)["title"] as String }
    }

    @Test
    fun `eq, in, the comparisons and between`() {
        assertThat(titles("{ title: { eq: \"delta\" } }")).containsExactly("delta")
        assertThat(titles("{ price: { in: [50, 100] } }")).containsExactly("Alpha", "beta_1")
        assertThat(titles("{ price: { lt: 75 } }")).containsExactly("Alpha")
        assertThat(titles("{ price: { le: 75 } }")).containsExactly("Alpha", "delta")
        assertThat(titles("{ price: { gt: 100 } }")).containsExactly("Gamma%")
        assertThat(titles("{ price: { ge: 100 } }")).containsExactly("beta_1", "Gamma%")
        assertThat(titles("{ price: { between: { from: 60, to: 110 } } }")).containsExactly("delta", "beta_1")
    }

    @Test
    fun `like and startsWith ignore case and treat percent, underscore and backslash as characters`() {
        assertThat(titles("{ title: { like: \"ALPH\" } }")).containsExactly("Alpha")
        assertThat(titles("{ title: { startsWith: \"gam\" } }")).containsExactly("Gamma%")
        assertThat(titles("{ title: { like: \"_\" } }")).containsExactly("beta_1")
        assertThat(titles("{ title: { like: \"%\" } }")).containsExactly("Gamma%")
        assertThat(titles("{ title: { startsWith: \"%\" } }")).isEmpty()
        assertThat(titles("{ title: { startsWith: \"_\" } }")).isEmpty()
        assertThat(titles("{ title: { like: \"\\\\\" } }")).isEmpty()
    }

    @Test
    fun `search finds a typo`() {
        assertThat(titles("{ title: { search: \"alpa\" } }")).containsExactly("Alpha")
    }

    @Test
    fun `has selects by an element of a JSON list`() {
        seed {
            val home = Warehouse().also { it.name = "main"; em.persist(it) }
            fun parcel(code: String, vararg marks: Pair<String, String>) = em.persist(Parcel().also {
                it.region = "EU"; it.code = code; it.label = code; it.barcode = code; it.warehouse = home
                it.marks = marks.map { (key, value) -> ParcelMark(key, value) }
            })
            parcel("a", "kind" to "gift", "size" to "o'k \"big\"")
            parcel("b", "kind" to "letter", "size" to "gift")
            parcel("c")
        }
        fun codes(filter: String): List<Any?> {
            val r = graphql.execute("{ parcels(filter: $filter, orderBy: [{ code: ASC }]) { nodes { code } } }")
            assertThat(r.errors).describedAs(r.toString()).isEmpty()
            return (r.get("parcels.nodes") as List<*>).map { (it as Map<*, *>)["code"] }
        }
        assertThat(codes("{ marks: { has: { key: \"kind\", value: \"gift\" } } }")).containsExactly("a")
        assertThat(codes("{ marks: { has: { key: \"size\", value: \"o'k \\\"big\\\"\" } } }")).containsExactly("a")
        assertThat(codes("{ not: { marks: { has: { key: \"kind\", value: \"gift\" } } } }")).containsExactly("b", "c")
    }

    @Test
    fun `isNull and the combinators`() {
        assertThat(titles("{ pack: { id: { isNull: true } } }")).hasSize(4)
        assertThat(titles("{ pack: { id: { isNull: false } } }")).isEmpty()
        assertThat(titles("{ or: [{ title: { eq: \"Alpha\" } }, { title: { eq: \"delta\" } }] }")).containsExactly("Alpha", "delta")
        assertThat(titles("{ and: [{ price: { ge: 75 } }, { price: { le: 100 } }] }")).containsExactly("delta", "beta_1")
        assertThat(titles("{ not: { price: { gt: 50 } } }")).containsExactly("Alpha")
    }

    @Test
    fun `a custom operation is in the schema of the filters it applies to, and filters`() {
        fun fields(type: String) = (graphql.execute("{ __type(name: \"$type\") { inputFields { name } } }").get("__type.inputFields") as List<*>).map { (it as Map<*, *>)["name"] }
        assertThat(fields("IntFilter")).contains("divisibleBy")
        assertThat(fields("StringFilter")).doesNotContain("divisibleBy")
        assertThat(titles("{ price: { divisibleBy: 50 } }")).containsExactly("Alpha", "beta_1", "Gamma%")
    }
}

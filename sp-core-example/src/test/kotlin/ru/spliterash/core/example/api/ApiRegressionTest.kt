package ru.spliterash.core.example.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.ApplicationEvent
import org.springframework.context.ApplicationListener
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.graphql.ExecutionGraphQlService
import org.springframework.graphql.support.DefaultExecutionGraphQlRequest
import ru.spliterash.core.data.events.EntityUpdatedEvent
import ru.spliterash.core.graphql.ApiLimitsInstrumentation
import ru.spliterash.core.test.assertSql
import ru.spliterash.core.test.measureSql
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/** Places where the generic API used to be wrong without an error. */
class ApiRegressionTest : ApiTest() {
    @Autowired
    lateinit var context: ConfigurableApplicationContext

    @Autowired
    lateinit var service: ExecutionGraphQlService

    private fun updates(block: () -> Unit): List<Pair<Int, Int>> {
        val seen = CopyOnWriteArrayList<Pair<Int, Int>>()
        val listener = ApplicationListener<ApplicationEvent> { e ->
            val change = (e as? org.springframework.context.PayloadApplicationEvent<*>)?.payload ?: e
            if (change is EntityUpdatedEvent<*>) seen += (change.before as ProductCategory).position to (change.entity as ProductCategory).position
        }
        context.addApplicationListener(listener)
        try { block() } finally { context.removeApplicationListener(listener) }
        return seen
    }

    @Test
    fun `a generated update publishes the update event with the previous state, a change of nothing does not`() {
        val id = category("cat", 1)
        assertThat(updates { graphql.execute("mutation { updateProductCategory(id: \"$id\", input: { position: 7 }) { __typename } }") }).containsExactly(1 to 7)
        assertThat(updates { graphql.execute("mutation { updateProductCategory(id: \"$id\", input: { position: 7 }) { __typename } }") }).isEmpty()
        val other = category("other", 2)
        assertThat(updates {
            graphql.execute("mutation { bulkUpdateProductCategory(input: { items: [{ id: \"$id\" }, { id: \"$other\" }], patch: { position: 9 } }) { __typename } }")
        }).containsExactly(7 to 9, 2 to 9)
    }

    @Test
    fun `children sorted by a field of a reference do not load the reference row by row`() {
        seed {
            for (c in 1..2) {
                val category = newCategory("c$c")
                for (p in 1..10) newProduct("t$p", p, category, RewardPack().also { it.name = "pack$c-$p"; it.content = emptyList(); em.persist(it) })
            }
        }
        assertSql(2) {
            val r = graphql.execute("{ productCategories { nodes { products(first: 10, orderBy: [{ pack: { name: ASC } }]) { nodes { title } } } } }")
            assertThat(r.errors).isEmpty()
        }
    }

    @Test
    fun `a cursor survives backslashes in the sorted text`() {
        val titles = listOf("a\\sa", "a\\sb", "a\\\\sc", "a;d", "b")
        seed { val c = newCategory("x"); titles.forEachIndexed { i, title -> newProduct(title, i + 1, c) } }
        val seen = ArrayList<String>()
        var after: String? = null
        repeat(titles.size) {
            val page = graphql.execute("query(\$a: String) { products(first: 1, after: \$a, orderBy: [{ title: ASC }]) { nodes { title } pageInfo { endCursor } } }", mapOf("a" to after))
            seen += page.get("products.nodes.0.title") as String
            after = page.get("products.pageInfo.endCursor") as String
        }
        assertThat(seen).containsExactlyInAnyOrderElementsOf(titles)
    }

    @Test
    fun `the largest page can be asked for with ordinary fields`() {
        assertThat(graphql.execute("{ products(first: 1000) { nodes { id title price version createdAt category { id name } } } }").errors).isEmpty()
        assertThat(graphql.execute("{ products(first: 1000) { nodes { category { products(first: 1000) { nodes { id } } } } } }").errors.toString()).contains("QUERY_TOO_COMPLEX")
    }

    @Test
    fun `introspection is refused inside a fragment too`() {
        for (query in listOf("{ __schema { queryType { name } } }", "{ ... on Query { __schema { queryType { name } } } }", "query { ...F } fragment F on Query { __type(name: \"Query\") { name } }")) {
            val request = DefaultExecutionGraphQlRequest(query, null, emptyMap(), null, "introspection", Locale.ROOT)
            request.configureExecutionInput { input, _ -> input.graphQLContext.put(ApiLimitsInstrumentation.NO_INTROSPECTION, true); input }
            val response = service.execute(request).block()!!
            assertThat(response.errors.map { it.message }).describedAs(query).containsExactly("Introspection is disabled for this request")
        }
    }

    @Test
    fun `the search does not reveal a closed field`() {
        seed { newAccount("nick", mail = "secretbox@example.com") }
        val (_, user) = account("default")
        assertThat(user.execute("{ search(query: \"secretbox\", types: [Account]) { title } }").get("search") as List<*>).isEmpty()
        assertThat(user.execute("{ search(query: \"nick\", types: [Account]) { title } }").get("search") as List<*>).hasSize(1)
        assertThat(graphql.execute("{ search(query: \"secretbox\", types: [Account]) { title } }").get("search") as List<*>).hasSize(1)
    }

    @Test
    fun `a page of the history has a limit and names the change group`() {
        val id = category("h")
        assertThat(graphql.execute("{ productCategoryHistory(id: \"$id\", limit: 1000000) { kind } }").errors.toString()).contains("limit must be between")
        assertThat(graphql.execute("{ productCategoryHistory(id: \"$id\") { changeGroupId } }").get("productCategoryHistory.0.changeGroupId")).isNotNull()
    }
}

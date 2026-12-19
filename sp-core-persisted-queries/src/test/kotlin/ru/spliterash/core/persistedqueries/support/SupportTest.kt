package ru.spliterash.core.persistedqueries.support

import graphql.ExecutionInput
import graphql.ExecutionResult
import graphql.GraphQL
import graphql.schema.idl.RuntimeWiring
import graphql.schema.idl.SchemaGenerator
import graphql.schema.idl.SchemaParser
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import ru.spliterash.core.persistedqueries.PersistedQueryPermissions
import ru.spliterash.core.persistedqueries.PersistedQueryStore
import ru.spliterash.core.persistedqueries.SpCorePersistedQuerySupport
import ru.spliterash.core.persistedqueries.sha256
import ru.spliterash.core.security.policy.AccessPolicy

class SupportTest {
    private val hello = "{ hello }"
    private val other = "{ other: hello }"
    private val stored = HashMap<String, String>()
    private val store = object : PersistedQueryStore {
        override fun find(hash: String) = stored[hash]
    }
    private val policy: AccessPolicy = Mockito.mock(AccessPolicy::class.java)

    @BeforeEach
    fun setUp() {
        stored.clear()
        stored[sha256(hello)] = hello
    }

    private fun graphql(strict: Boolean): GraphQL {
        val schema = SchemaGenerator().makeExecutableSchema(
            SchemaParser().parse("type Query { hello: String }"),
            RuntimeWiring.newRuntimeWiring().type("Query") { it.dataFetcher("hello") { "world" } }.build(),
        )
        return GraphQL.newGraphQL(schema).preparsedDocumentProvider(SpCorePersistedQuerySupport(store, policy, strict, 100)).build()
    }

    private fun run(graphql: GraphQL, query: String?, hash: String?): ExecutionResult {
        val b = ExecutionInput.newExecutionInput().query(query ?: "")
        if (hash != null) b.extensions(mapOf("persistedQuery" to mapOf("version" to 1, "sha256Hash" to hash)))
        return graphql.execute(b.build())
    }

    private fun ExecutionResult.classification() = errors.single().errorType.toString()

    @Test
    fun `a known hash runs the stored query`() {
        val result = run(graphql(false), null, sha256(hello))
        assertThat(result.errors.map { it.message }).isEmpty()
        assertThat(result.getData<Map<String, Any>>()).containsEntry("hello", "world")
    }

    @Test
    fun `an unknown hash is PERSISTED_QUERY_NOT_FOUND and nothing runs`() {
        val result = run(graphql(false), null, sha256(other))
        assertThat(result.classification()).isEqualTo("PERSISTED_QUERY_NOT_FOUND")
        assertThat(result.isDataPresent).isFalse()
    }

    @Test
    fun `the text of another query under the hash is rejected and not cached`() {
        val g = graphql(false)
        val result = run(g, other, sha256(hello + "x"))
        assertThat(result.classification()).isEqualTo("PERSISTED_QUERY_HASH_MISMATCH")
        assertThat(run(g, null, sha256(hello + "x")).classification()).isEqualTo("PERSISTED_QUERY_NOT_FOUND")
    }

    @Test
    fun `the lenient mode learns a verified pair in memory only`() {
        val g = graphql(false)
        assertThat(run(g, null, sha256(other)).classification()).isEqualTo("PERSISTED_QUERY_NOT_FOUND")
        assertThat(run(g, other, sha256(other)).errors).isEmpty()
        assertThat(run(g, null, sha256(other)).errors).isEmpty()
        assertThat(stored).doesNotContainKey(sha256(other))
    }

    @Test
    fun `the strict mode refuses a text of the client without customQuery`() {
        val g = graphql(true)
        assertThat(run(g, other, null).classification()).isEqualTo("ONLY_PERSISTED_QUERY_ALLOWED")
        assertThat(run(g, other, sha256(other)).classification()).isEqualTo("ONLY_PERSISTED_QUERY_ALLOWED")
        assertThat(run(g, null, sha256(other)).classification()).isEqualTo("PERSISTED_QUERY_NOT_FOUND")
    }

    @Test
    fun `the strict mode runs the texts of the store by hash and by text`() {
        val g = graphql(true)
        assertThat(run(g, null, sha256(hello)).errors).isEmpty()
        assertThat(run(g, hello, null).errors).isEmpty()
        assertThat(run(g, hello, sha256(hello)).errors).isEmpty()
    }

    @Test
    fun `customQuery lets an administrator send any text in the strict mode`() {
        Mockito.`when`(policy.isUnconditional(PersistedQueryPermissions.CustomQuery)).thenReturn(true)
        val g = graphql(true)
        assertThat(run(g, other, null).errors).isEmpty()
        assertThat(run(g, other, sha256(other)).errors).isEmpty()
    }
}

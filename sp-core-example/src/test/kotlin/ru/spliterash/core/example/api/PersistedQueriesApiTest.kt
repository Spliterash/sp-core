package ru.spliterash.core.example.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.test.context.TestPropertySource
import java.security.MessageDigest

private fun sha256(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

private fun item(query: String, hash: String = sha256(query)) = mapOf("hash" to hash, "query" to query)

/** The manifest mutations of persisted queries with the `db` storage: needs the global permissions `uploadPersistedQueries` and `reloadPersistedQueries`. */
@TestPropertySource(properties = ["sp-core.persisted-queries.enabled=true", "sp-core.persisted-queries.storage=db"])
class PersistedQueriesApiTest : ApiTest() {
    private val upload = "mutation(\$q: [PersistedQueryInput!]!) { uploadPersistedQueries(input: { queries: \$q }) { __typename ... on PersistedQueriesUploaded { added total } ... on ValidationFailed { violations { path code } } } }"

    private fun rows() = (em.createNativeQuery("select count(*) from persisted_query").singleResult as Number).toInt()

    @Test
    fun `the same manifest uploaded twice succeeds both times and leaves one row per hash`() {
        val manifest = listOf(item("{ shops { totalCount } }"), item("{ products { totalCount } }"))
        val first = graphql.execute(upload, mapOf("q" to manifest))
        assertThat(first.expectMember("PersistedQueriesUploaded", "uploadPersistedQueries")).containsEntry("added", 2).containsEntry("total", 2)
        val second = graphql.execute(upload, mapOf("q" to manifest))
        assertThat(second.expectMember("PersistedQueriesUploaded", "uploadPersistedQueries")).containsEntry("added", 0).containsEntry("total", 2)
        assertThat(rows()).isEqualTo(2)
    }

    @Test
    fun `a wrong hash in the manifest is ValidationFailed with the path of the element and nothing is written`() {
        val manifest = listOf(item("{ shops { totalCount } }"), item("{ products { totalCount } }"), item("{ accounts { totalCount } }", hash = sha256("another text")))
        val result = graphql.execute(upload, mapOf("q" to manifest))
        val failed = result.expectMember("ValidationFailed", "uploadPersistedQueries")
        assertThat((failed["violations"] as List<*>).map { (it as Map<*, *>)["path"] }).containsExactly(listOf("queries", "2", "hash"))
        assertThat(rows()).isZero()
    }

    @Test
    fun `a document that does not parse is ValidationFailed too`() {
        val result = graphql.execute(upload, mapOf("q" to listOf(item("{ shops {"))))
        val failed = result.expectMember("ValidationFailed", "uploadPersistedQueries")
        assertThat((failed["violations"] as List<*>).map { (it as Map<*, *>)["path"] }).containsExactly(listOf("queries", "0", "query"))
    }

    @Test
    fun `without the global permission both mutations are refused`() {
        val (_, user) = account("default")
        val denied = user.execute(upload, mapOf("q" to listOf(item("{ shops { totalCount } }"))))
        assertThat(denied.classification).isEqualTo("FORBIDDEN")
        assertThat(denied.extension("permission")).isEqualTo("global.uploadPersistedQueries")
        assertThat(anonymous.execute("mutation { reloadPersistedQueries { __typename } }").extension("permission")).isEqualTo("global.reloadPersistedQueries")
        assertThat(rows()).isZero()
    }

    @Test
    fun `reload is refused for the db storage with the reason`() {
        val failed = graphql.execute("mutation { reloadPersistedQueries { __typename ... on ValidationFailed { violations { code } } } }").expectMember("ValidationFailed", "reloadPersistedQueries")
        assertThat((failed["violations"] as List<*>).map { (it as Map<*, *>)["code"] }).containsExactly("storage")
    }
}

/** The `folder` storage is read-only for the API: an upload is refused, the folder is read again by `reloadPersistedQueries`. */
@TestPropertySource(properties = ["sp-core.persisted-queries.enabled=true", "sp-core.persisted-queries.storage=folder", "sp-core.persisted-queries.folder=build/persisted-queries-test"])
class PersistedQueriesFolderApiTest : ApiTest() {
    companion object {
        private val folder = java.io.File("build/persisted-queries-test")

        init {
            folder.mkdirs()
            folder.resolve("web.json").writeText("""{"${sha256("{ shops { totalCount } }")}": "{ shops { totalCount } }"}""")
        }
    }

    @Test
    fun `an upload is refused for the folder storage and reload reads the folder`() {
        val refused = graphql.execute("mutation(\$q: [PersistedQueryInput!]!) { uploadPersistedQueries(input: { queries: \$q }) { __typename ... on ValidationFailed { violations { code } } } }", mapOf("q" to listOf(item("{ products { totalCount } }"))))
        assertThat((refused.expectMember("ValidationFailed", "uploadPersistedQueries")["violations"] as List<*>).map { (it as Map<*, *>)["code"] }).containsExactly("storage")
        folder.resolve("more.json").writeText("""{"${sha256("{ products { totalCount } }")}": "{ products { totalCount } }"}""")
        try {
            val reloaded = graphql.execute("mutation { reloadPersistedQueries { __typename ... on PersistedQueriesReloaded { count } } }")
            assertThat(reloaded.expectMember("PersistedQueriesReloaded", "reloadPersistedQueries")).containsEntry("count", 2)
        } finally {
            folder.resolve("more.json").delete()
        }
    }
}

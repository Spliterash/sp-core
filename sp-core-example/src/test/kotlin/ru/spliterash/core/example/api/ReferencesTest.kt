package ru.spliterash.core.example.api

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.spi.ThrowableProxy
import ch.qos.logback.core.read.ListAppender
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import ru.spliterash.core.graphql.ReferenceGroups
import ru.spliterash.core.security.policy.AccessPolicy.Access
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Who refers to a record: foreign keys and ids inside JSON, on PostgreSQL. */
class ReferencesTest : ApiTest() {
    @Autowired
    lateinit var groups: ReferenceGroups

    private fun pack(name: String, refs: List<String> = emptyList()): String =
        graphql.execute(
            "mutation(\$i: CreateRewardPackInput!) { createRewardPack(input: \$i) { __typename ... on RewardPack { id } ... on ValidationFailed { violations { path code } } } }",
            mapOf("i" to mapOf("name" to name, "content" to refs.map { mapOf("packContent" to mapOf("packId" to it)) })),
        ).let { check(it.get("createRewardPack.__typename") == "RewardPack") { it.toString() }; it.get("createRewardPack.id") as String }

    private val deletePack = "mutation(\$id: ID!) { deleteRewardPack(id: \$id, expectedVersion: 0) { __typename ... on HasReferences { references { type field count } } } }"

    @Test
    fun `a rolled back delete reports the references from a separate read-only transaction, without 25P02`() {
        val category = seed { newCategory("busy").also { c -> repeat(3) { newProduct("p$it", 10 * it, c) } } }
        val appender = ListAppender<ILoggingEvent>().also { it.start() }
        val root = LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as Logger
        root.addAppender(appender)
        val result = try {
            graphql.execute("mutation { deleteProductCategory(id: \"${category.id}\", expectedVersion: 0) { __typename ... on HasReferences { references { type field count } } } }")
        } finally {
            root.detachAppender(appender)
        }
        assertThat(result.get("deleteProductCategory.__typename")).isEqualTo("HasReferences")
        assertThat(result.get("deleteProductCategory.references")).isEqualTo(listOf(mapOf("type" to "Product", "field" to "category", "count" to 3)))
        val text = appender.list.flatMap { e -> listOf(e.formattedMessage) + generateSequence((e.throwableProxy as? ThrowableProxy)?.throwable) { it.cause }.map { it.message }.toList() }
        assertThat(text.filterNotNull().filter { "25P02" in it || "current transaction is aborted" in it }).isEmpty()
    }

    @Test
    fun `a write that references a pack holds it, and the delete of that pack waits and then answers HasReferences`() {
        val inner = pack("inner")
        val locked = CountDownLatch(1)
        val release = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val writer = pool.submit {
                tx.executeWithoutResult {
                    groups.lockExisting(RewardPack::class.java, setOf(UUID.fromString(inner)))
                    locked.countDown()
                    release.await(30, TimeUnit.SECONDS)
                    em.persist(RewardPack().also { it.name = "outer"; it.content = listOf(PackContent(UUID.fromString(inner))) })
                }
            }
            assertThat(locked.await(30, TimeUnit.SECONDS)).isTrue()
            val deleter = pool.submit<ru.spliterash.core.test.GraphQlResult> { graphql.execute(deletePack, mapOf("id" to inner)) }
            // The delete is blocked on the share lock of the writer, so it has not finished.
            val deadline = System.currentTimeMillis() + 20_000
            while (!waitingOnLock() && System.currentTimeMillis() < deadline) Thread.sleep(50)
            assertThat(waitingOnLock()).describedAs("the delete waits for the write").isTrue()
            assertThat(deleter.isDone).isFalse()
            release.countDown()
            writer.get(30, TimeUnit.SECONDS)
            val result = deleter.get(30, TimeUnit.SECONDS)
            assertThat(result.get("deleteRewardPack.__typename")).describedAs(result.toString()).isEqualTo("HasReferences")
            assertThat(result.get("deleteRewardPack.references.0.field")).isEqualTo("content")
        } finally {
            release.countDown()
            pool.shutdown()
        }
    }

    private fun waitingOnLock() = dataSource.connection.use { c ->
        c.createStatement().use { s -> s.executeQuery("select count(*) from pg_stat_activity where wait_event_type = 'Lock'").use { it.next(); it.getInt(1) > 0 } }
    }

    @Test
    fun `a pack that another pack holds in its json cannot be deleted, and the check ran against the json`() {
        val inner = pack("inner")
        pack("outer", listOf(inner))
        val result = graphql.execute(deletePack, mapOf("id" to inner))
        assertThat(result.get("deleteRewardPack.references")).isEqualTo(listOf(mapOf("type" to "RewardPack", "field" to "content", "count" to 1)))
    }

    private val whereUsed = "query(\$type: EntityType!, \$id: ID!) { whereUsed(type: \$type, id: \$id) { type field count ids } }"

    @Test
    fun `whereUsed lists foreign keys and json references with ids`() {
        val inner = pack("inner")
        val outer = pack("outer", listOf(inner))
        val product = seed { newProduct("p", 1, newCategory("c"), em.find(RewardPack::class.java, UUID.fromString(inner))).id.toString() }
        val groups = graphql.execute(whereUsed, mapOf("type" to "RewardPack", "id" to inner)).get("whereUsed") as List<*>
        assertThat(groups.map { (it as Map<*, *>).let { g -> listOf(g["type"], g["field"], g["count"], g["ids"]) } })
            .containsExactlyInAnyOrder(listOf("Product", "pack", 1, listOf(product)), listOf("RewardPack", "content", 1, listOf(outer)))
    }

    @Test
    fun `whereUsed hides ids of a type that is readable only under a condition, and is FORBIDDEN without a read right`() {
        val category = seed { newCategory("c").also { c -> newProduct("a", 1, c); newProduct("b", 2, c) } }.id.toString()
        policy.read("Product", Access.Conditional { true })
        val hidden = graphql.execute(whereUsed, mapOf("type" to "ProductCategory", "id" to category))
        assertThat(hidden.get("whereUsed.0.count")).isEqualTo(2)
        assertThat(hidden.get("whereUsed.0.ids")).isNull()

        policy.read("ProductCategory", Access.None)
        val forbidden = graphql.execute(whereUsed, mapOf("type" to "ProductCategory", "id" to category))
        assertThat(forbidden.classification).isEqualTo("FORBIDDEN")
    }
}

package ru.spliterash.core.example.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class ScheduledOperationTest : ApiTest() {
    @org.springframework.beans.factory.annotation.Autowired
    lateinit var tasks: List<com.github.kagkarlsson.scheduler.task.Task<*>>

    @org.springframework.beans.factory.annotation.Autowired
    lateinit var author: CountingAuthor

    @org.springframework.beans.factory.annotation.Autowired
    lateinit var json: tools.jackson.databind.json.JsonMapper

    @org.springframework.beans.factory.annotation.Autowired
    lateinit var operations: ru.spliterash.core.graphql.scheduled.ScheduledOperations

    private val schedule = "mutation(\$at: Instant!, \$doc: String!, \$vars: String) { scheduleOperation(input: { runAt: \$at, document: \$doc, variables: \$vars }) { __typename ... on ScheduledOperation { id version status } ... on ValidationFailed { violations { path code } } } }"

    private fun scheduleIn(delay: Duration, document: String, variables: String? = null) =
        graphql.execute(schedule, mapOf("at" to Instant.now().plus(delay).toString(), "doc" to document, "vars" to variables))

    private fun status(id: String) = graphql.execute("{ __typename }").let {
        seed { em.createQuery("select s.status, s.errorCode from ScheduledOperation s where s.id = :id", jakarta.persistence.Tuple::class.java).setParameter("id", java.util.UUID.fromString(id)).singleResult }
    }

    private fun waitFor(id: String): jakarta.persistence.Tuple {
        val deadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < deadline) {
            val row = status(id)
            if (row.get(0).toString() !in setOf("PENDING", "RUNNING")) return row
            Thread.sleep(200)
        }
        error("The operation did not finish")
    }

    @Test
    fun `a document with an unknown field is a validation failure on the document`() {
        val result = scheduleIn(Duration.ofMinutes(5), "mutation { noSuchMutation { __typename } }")
        assertThat(result.get("scheduleOperation.__typename")).isEqualTo("ValidationFailed")
        assertThat(result.get("scheduleOperation.violations.0.path")).isEqualTo(listOf("document"))
        assertThat(seed { em.createQuery("select count(s) from ScheduledOperation s", java.lang.Long::class.java).singleResult.toLong() }).isEqualTo(0L)
    }

    @Test
    fun `only a mutation can be scheduled, and not a scheduling one`() {
        assertThat(scheduleIn(Duration.ofMinutes(5), "{ products { totalCount } }").get("scheduleOperation.violations.0.code")).isEqualTo("mutationOnly")
        val nested = scheduleIn(Duration.ofMinutes(5), "mutation { scheduleOperation(input: { runAt: \"2099-01-01T00:00:00Z\", document: \"x\" }) { __typename } }")
        assertThat(nested.get("scheduleOperation.violations.0.code")).isEqualTo("notSchedulable")
        val hidden = scheduleIn(Duration.ofMinutes(5), "mutation { ...F } fragment F on Mutation { ... on Mutation { cancelScheduledOperation(input: { id: \"1\" }) { __typename } } }")
        assertThat(hidden.get("scheduleOperation.violations.0.code")).isEqualTo("notSchedulable")
    }

    @Test
    fun `a scheduled mutation runs once at its time and records success`() {
        val document = "mutation { createProductCategory(input: { name: \"scheduled\" }) { __typename } }"
        val id = scheduleIn(Duration.ofSeconds(1), document).get("scheduleOperation.id") as String
        val row = waitFor(id)
        assertThat(row.get(0).toString()).isEqualTo("SUCCEEDED")
        assertThat(graphql.execute("{ productCategories { totalCount } }").get("productCategories.totalCount")).isEqualTo(1)
    }

    @Test
    fun `an operation cut short by a crash is reported, not repeated`() {
        val id = java.util.UUID.fromString(scheduleIn(Duration.ofMinutes(5), "mutation { createProductCategory(input: { name: \"twice\" }) { __typename } }").get("scheduleOperation.id") as String)
        seed { em.find(ru.spliterash.core.graphql.scheduled.ScheduledOperation::class.java, id).status = ru.spliterash.core.graphql.scheduled.ScheduledOperationStatus.RUNNING }
        operations.run(id)
        assertThat(status(id.toString()).toArray().map { it.toString() }).containsExactly("FAILED", "INTERRUPTED")
        assertThat(graphql.execute("{ productCategories { totalCount } }").get("productCategories.totalCount")).isEqualTo(0)
    }

    @Test
    fun `a stale version fails the operation with VERSION_CONFLICT`() {
        val category = category("old")
        val document = "mutation { updateProductCategory(id: \"$category\", expectedVersion: 5, input: { position: 3 }) { __typename } }"
        val id = scheduleIn(Duration.ofSeconds(1), document).get("scheduleOperation.id") as String
        val row = waitFor(id)
        assertThat(row.get(0).toString()).isEqualTo("FAILED")
        assertThat(row.get(1)).isEqualTo("VERSION_CONFLICT")
    }

    @Test
    fun `a cancelled operation does not run`() {
        val document = "mutation { createProductCategory(input: { name: \"never\" }) { __typename } }"
        val scheduled = scheduleIn(Duration.ofSeconds(2), document)
        val id = scheduled.get("scheduleOperation.id") as String
        val cancelled = graphql.execute("mutation { cancelScheduledOperation(input: { id: \"$id\", expectedVersion: 0 }) { __typename ... on ScheduledOperation { status } } }")
        assertThat(cancelled.get("cancelScheduledOperation.status")).isEqualTo("CANCELLED")
        Thread.sleep(4000)
        assertThat(graphql.execute("{ productCategories { totalCount } }").get("productCategories.totalCount")).isEqualTo(0)
        val again = graphql.execute("mutation { cancelScheduledOperation(input: { id: \"$id\", expectedVersion: 1 }) { __typename } }")
        assertThat(again.get("cancelScheduledOperation.__typename")).describedAs(again.toString()).isEqualTo("ValidationFailed")
    }

    @Test
    fun `two scheduler instances run every due operation exactly once`() {
        author.runs.set(0)
        val ids = (1..20).map { n ->
            scheduleIn(Duration.ofSeconds(1), "mutation { createProductCategory(input: { name: \"once-$n\" }) { __typename } }").get("scheduleOperation.id") as String
        }
        // A second scheduler of its own on the same database polls for the same executions.
        val serializer = object : com.github.kagkarlsson.scheduler.serializer.Serializer {
            override fun serialize(data: Any?): ByteArray? = data?.let { json.writeValueAsBytes(it) }
            override fun <T : Any> deserialize(clazz: Class<T>, serializedData: ByteArray?): T? = serializedData?.let { json.readValue(it, clazz) }
        }
        val second = com.github.kagkarlsson.scheduler.Scheduler.create(dataSource, tasks)
            .serializer(serializer).pollingInterval(Duration.ofMillis(100)).threads(4).schedulerName(com.github.kagkarlsson.scheduler.SchedulerName.Fixed("second-instance")).build()
        second.start()
        try {
            ids.forEach { assertThat(waitFor(it).get(0).toString()).isEqualTo("SUCCEEDED") }
        } finally {
            second.stop()
        }
        assertThat(author.runs.get()).isEqualTo(20)
        assertThat(seed { em.createQuery("select count(c) from ProductCategory c", java.lang.Long::class.java).singleResult.toLong() }).isEqualTo(20L)
    }
}

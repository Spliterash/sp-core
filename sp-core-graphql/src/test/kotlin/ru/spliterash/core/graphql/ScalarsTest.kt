package ru.spliterash.core.graphql

import graphql.ExecutionInput
import graphql.GraphQL
import graphql.schema.idl.RuntimeWiring
import graphql.schema.idl.SchemaGenerator
import graphql.schema.idl.SchemaParser
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class ScalarsTest {
    private val graphql: GraphQL = run {
        val registry = SchemaParser().parse(
            """
            scalar Instant
            scalar Duration
            type Query { echo(at: Instant, wait: Duration): String  now: Instant  pause: Duration }
            """.trimIndent(),
        )
        val wiring = RuntimeWiring.newRuntimeWiring().scalar(Scalars.INSTANT).scalar(Scalars.DURATION)
            .type("Query") { type ->
                type.dataFetcher("echo") { env -> "${env.getArgument<Instant>("at")}|${env.getArgument<Duration>("wait")}" }
                    .dataFetcher("now") { Instant.parse("2026-12-19T10:00:00Z") }
                    .dataFetcher("pause") { Duration.ofMinutes(5) }
            }
            .build()
        GraphQL.newGraphQL(SchemaGenerator().makeExecutableSchema(registry, wiring)).build()
    }

    private fun run(query: String, variables: Map<String, Any?> = emptyMap()) =
        graphql.execute(ExecutionInput.newExecutionInput().query(query).variables(variables).build())

    @Test
    fun `a moment with an offset is accepted as the same moment in UTC, in a literal and in a variable`() {
        val literal = run("""{ echo(at: "2026-12-19T13:00:00+03:00") }""")
        val variable = run("query(\$at: Instant) { echo(at: \$at) }", mapOf("at" to "2026-12-19T13:00:00+03:00"))

        assertThat(literal.errors).isEmpty()
        assertThat(literal.getData<Map<String, Any?>>()!!["echo"]).isEqualTo("2026-12-19T10:00:00Z|null")
        assertThat(variable.getData<Map<String, Any?>>()!!["echo"]).isEqualTo("2026-12-19T10:00:00Z|null")
    }

    @Test
    fun `moments and durations are printed as ISO-8601`() {
        val result = run("{ now pause }")

        assertThat(result.getData<Map<String, Any?>>()!!).containsEntry("now", "2026-12-19T10:00:00Z").containsEntry("pause", "PT5M")
    }

    @Test
    fun `a duration that is not ISO-8601 is an error of the argument, not a crash`() {
        val literal = run("""{ echo(wait: "5 minutes") }""")
        val variable = run("query(\$wait: Duration) { echo(wait: \$wait) }", mapOf("wait" to "5 minutes"))

        assertThat(literal.errors).hasSize(1)
        assertThat(literal.errors.single().message).contains("Duration")
        assertThat(variable.errors).hasSize(1)
        assertThat(variable.errors.single().message).contains("Not an ISO-8601 Duration")
        assertThat(run("""{ echo(at: "yesterday") }""").errors).hasSize(1)
        assertThat(run("""{ echo(at: 5) }""").errors).hasSize(1)
    }
}

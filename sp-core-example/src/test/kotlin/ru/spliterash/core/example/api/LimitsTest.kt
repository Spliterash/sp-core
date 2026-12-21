package ru.spliterash.core.example.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import ru.spliterash.core.test.assertSql

class LimitsTest : ApiTest() {
    @Test
    fun `a query above the complexity limit is rejected before any SQL`() {
        val result = assertSql(0) {
            graphql.execute("{ productCategories(first: 1000) { nodes { products(first: 1000) { nodes { id } } } } }")
        }
        assertThat(result.classification).isEqualTo("QUERY_TOO_COMPLEX")
        assertThat(result.data).isNull()
    }

    @Test
    fun `a query deeper than the limit is rejected`() {
        var nested = "id"
        repeat(8) { nested = "category { products { nodes { $nested } } }" }
        val result = assertSql(0) { graphql.execute("{ products { nodes { $nested } } }") }
        assertThat(result.classification).isEqualTo("QUERY_TOO_COMPLEX")
    }

    @Test
    fun `introspection is refused only when the request asks for it`() {
        val standardIntrospection = """
            query IntrospectionQuery {
              __schema {
                queryType { name }
                mutationType { name }
                types {
                  ...FullType
                }
              }
            }
            fragment FullType on __Type {
              kind name
              fields(includeDeprecated: true) {
                name
                args { ...InputValue }
                type { ...TypeRef }
              }
              inputFields { ...InputValue }
            }
            fragment InputValue on __InputValue {
              name
              type { ...TypeRef }
            }
            fragment TypeRef on __Type {
              kind name
              ofType { kind name ofType { kind name ofType { kind name ofType { kind name ofType { kind name ofType { kind name ofType { kind name } } } } } } }
            }
        """.trimIndent()
        assertThat(graphql.execute(standardIntrospection).get("__schema.queryType.name")).isEqualTo("Query")
        val refused = graphql.execute("{ __schema { queryType { name } } }", context = mapOf("spcore.noIntrospection" to true))
        assertThat(refused.classification).isEqualTo("FORBIDDEN")
    }
}

package ru.spliterash.core.example.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class ConstraintsTest : ApiTest() {
    @Test
    fun `a reference to a missing record is a violation of the reference field, not a server error`() {
        val result = graphql.execute(
            "mutation(\$i: CreateProductInput!) { createProduct(input: \$i) { __typename ... on ValidationFailed { violations { path code } } } }",
            mapOf("i" to mapOf("title" to "orphan", "categoryId" to UUID.randomUUID().toString())),
        )
        assertThat(result.get("createProduct.__typename")).describedAs(result.toString()).isEqualTo("ValidationFailed")
        assertThat(result.get("createProduct.violations.0.path")).isEqualTo(listOf("categoryId"))
    }

    @Test
    fun `two creations with the same unique key give one record and one ValidationFailed`() {
        val pool = Executors.newFixedThreadPool(2)
        try {
            val results = (1..2).map {
                pool.submit(Callable {
                    graphql.execute(
                        "mutation(\$i: CreateProductCategoryInput!) { createProductCategory(input: \$i) { __typename } }",
                        mapOf("i" to mapOf("name" to "race")),
                    ).get("createProductCategory.__typename")
                })
            }.map { it.get() }
            assertThat(results).containsExactlyInAnyOrder("ProductCategory", "ValidationFailed")
        } finally {
            pool.shutdown()
        }
    }

    @Test
    fun `two parallel updates with the same version give one winner and one VersionConflict`() {
        val id = category("parallel")
        val pool = Executors.newFixedThreadPool(2)
        try {
            val results = (1..2).map { n ->
                pool.submit(Callable {
                    graphql.execute(
                        "mutation(\$id: ID!, \$i: UpdateProductCategoryInput!) { updateProductCategory(id: \$id, expectedVersion: 0, input: \$i) { __typename } }",
                        mapOf("id" to id, "i" to mapOf("position" to n)),
                    ).get("updateProductCategory.__typename")
                })
            }.map { it.get() }
            assertThat(results).containsExactlyInAnyOrder("ProductCategory", "VersionConflict")
        } finally {
            pool.shutdown()
        }
    }
}

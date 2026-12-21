package ru.spliterash.core.example.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class CrudTest : ApiTest() {
    private val create = "mutation(\$i: CreateProductCategoryInput!) { createProductCategory(input: \$i) { __typename ... on ProductCategory { id version name position } ... on ValidationFailed { violations { path code } } } }"
    private val update = "mutation(\$id: ID!, \$v: Int!, \$i: UpdateProductCategoryInput!) { updateProductCategory(id: \$id, expectedVersion: \$v, input: \$i) { __typename ... on ProductCategory { version name position } ... on VersionConflict { currentVersion current { ... on ProductCategory { name } } } ... on ValidationFailed { violations { path code } } } }"

    @Test
    fun `a category is created, updated and deleted without any handwritten code`() {
        val created = graphql.execute(create, mapOf("i" to mapOf("name" to "knives", "position" to 2)))
        assertThat(created.get("createProductCategory.__typename")).isEqualTo("ProductCategory")
        assertThat(created.get("createProductCategory.version")).isEqualTo(0)
        val id = created.get("createProductCategory.id") as String

        val updated = graphql.execute(update, mapOf("id" to id, "v" to 0, "i" to mapOf("name" to "blades")))
        assertThat(updated.get("updateProductCategory.name")).isEqualTo("blades")
        assertThat(updated.get("updateProductCategory.position")).isEqualTo(2)
        assertThat(updated.get("updateProductCategory.version")).isEqualTo(1)

        val deleted = graphql.execute("mutation(\$id: ID!) { deleteProductCategory(input: { id: \$id, expectedVersion: 1 }) { __typename ... on Deleted { id } } }", mapOf("id" to id))
        assertThat(deleted.get("deleteProductCategory.__typename")).isEqualTo("Deleted")
        assertThat(graphql.execute("{ productCategory(id: \"$id\") { id } }").get("productCategory")).isNull()
    }

    @Test
    fun `update and delete succeed without expectedVersion`() {
        val id = category("no-version")
        val updated = graphql.execute("mutation(\$id: ID!) { updateProductCategory(id: \$id, input: { name: \"updated-no-version\" }) { __typename ... on ProductCategory { name version } } }", mapOf("id" to id))
        assertThat(updated.get("updateProductCategory.__typename")).isEqualTo("ProductCategory")
        assertThat(updated.get("updateProductCategory.name")).isEqualTo("updated-no-version")
        assertThat(updated.get("updateProductCategory.version")).isEqualTo(1)

        val deleted = graphql.execute("mutation(\$id: ID!) { deleteProductCategory(input: { id: \$id }) { __typename ... on Deleted { id } } }", mapOf("id" to id))
        assertThat(deleted.get("deleteProductCategory.__typename")).isEqualTo("Deleted")
    }

    @Test
    fun `a stale version is a VersionConflict with the current state and changes nothing`() {
        val id = category("stale")
        graphql.execute(update, mapOf("id" to id, "v" to 0, "i" to mapOf("name" to "fresh")))

        val stale = graphql.execute(update, mapOf("id" to id, "v" to 0, "i" to mapOf("name" to "late")))
        assertThat(stale.get("updateProductCategory.__typename")).isEqualTo("VersionConflict")
        assertThat(stale.get("updateProductCategory.currentVersion")).isEqualTo(1)
        assertThat(stale.get("updateProductCategory.current.name")).isEqualTo("fresh")
    }

    @Test
    fun `an explicit null for a required field and a broken rule are reported with their paths`() {
        val id = category("rules")
        val nullName = graphql.execute(update, mapOf("id" to id, "v" to 0, "i" to mapOf("name" to null)))
        assertThat(nullName.get("updateProductCategory.__typename")).isEqualTo("ValidationFailed")
        assertThat(nullName.get("updateProductCategory.violations.0.path")).isEqualTo(listOf("name"))
        assertThat(nullName.get("updateProductCategory.violations.0.code")).isEqualTo("notNull")

        val negative = graphql.execute(update, mapOf("id" to id, "v" to 0, "i" to mapOf("position" to -1)))
        assertThat(negative.get("updateProductCategory.violations.0.path")).isEqualTo(listOf("position"))
    }

    @Test
    fun `a duplicate name is a unique violation on the field, not a server error`() {
        category("same")
        val duplicate = graphql.execute(create, mapOf("i" to mapOf("name" to "same")))
        assertThat(duplicate.get("createProductCategory.__typename")).isEqualTo("ValidationFailed")
        assertThat(duplicate.get("createProductCategory.violations.0.path")).isEqualTo(listOf("name"))
        assertThat(duplicate.get("createProductCategory.violations.0.code")).isEqualTo("unique")
    }
}

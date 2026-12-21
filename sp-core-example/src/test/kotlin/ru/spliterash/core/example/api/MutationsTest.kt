package ru.spliterash.core.example.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class MutationsTest : ApiTest() {
    private fun product(title: String, categoryId: String, packId: String? = null): String {
        val r = graphql.execute(
            "mutation(\$i: CreateProductInput!) { createProduct(input: \$i) { __typename ... on Product { id } ... on ValidationFailed { violations { path code } } ... on CategoryFrozen { category } } }",
            mapOf("i" to mapOf("title" to title, "categoryId" to categoryId, "packId" to packId, "price" to 100)),
        )
        check(r.get("createProduct.__typename") == "Product") { r.toString() }
        return r.get("createProduct.id") as String
    }

    private fun pack(name: String, refs: List<String> = emptyList()): String {
        val r = graphql.execute(
            "mutation(\$i: CreateRewardPackInput!) { createRewardPack(input: \$i) { __typename ... on RewardPack { id } ... on ValidationFailed { violations { path code } } } }",
            mapOf("i" to mapOf("name" to name, "content" to refs.map { mapOf("packContent" to mapOf("packId" to it)) })),
        )
        check(r.get("createRewardPack.__typename") == "RewardPack") { r.toString() }
        return r.get("createRewardPack.id") as String
    }

    private val deleteCategory = "mutation(\$id: ID!) { deleteProductCategory(input: { id: \$id, expectedVersion: 0 }) { __typename ... on HasReferences { references { type field count ids } } } }"

    @Test
    fun `a category with products reports who references it and is deleted once they are gone`() {
        val category = category("busy")
        val product = product("p", category)

        val blocked = graphql.execute(deleteCategory, mapOf("id" to category))
        assertThat(blocked.get("deleteProductCategory.__typename")).isEqualTo("HasReferences")
        assertThat(blocked.get("deleteProductCategory.references.0.type")).isEqualTo("Product")
        assertThat(blocked.get("deleteProductCategory.references.0.field")).isEqualTo("category")
        assertThat(blocked.get("deleteProductCategory.references.0.count")).isEqualTo(1)

        graphql.execute("mutation { deleteProduct(input: { id: \"$product\", expectedVersion: 0 }) { __typename } }")
        assertThat(graphql.execute(deleteCategory, mapOf("id" to category)).get("deleteProductCategory.__typename")).isEqualTo("Deleted")
    }

    @Test
    fun `an entity nobody can reference has no HasReferences in its delete result`() {
        val members = graphql.execute("{ __type(name: \"DeleteProductResult\") { possibleTypes { name } } }").get("__type.possibleTypes") as List<*>
        assertThat(members.map { (it as Map<*, *>)["name"] }).doesNotContain("HasReferences").contains("Deleted", "NotFound", "VersionConflict")
    }

    @Test
    fun `a json reference to a missing record is a validation failure on its path`() {
        val missing = "00000000-0000-0000-0000-000000000001"
        val r = graphql.execute(
            "mutation(\$i: CreateRewardPackInput!) { createRewardPack(input: \$i) { __typename ... on ValidationFailed { violations { path code } } } }",
            mapOf("i" to mapOf("name" to "bad", "content" to listOf(mapOf("packContent" to mapOf("packId" to missing))))),
        )
        assertThat(r.get("createRewardPack.__typename")).isEqualTo("ValidationFailed")
        assertThat(r.get("createRewardPack.violations.0.code")).isEqualTo("reference.notFound")
        assertThat(r.get("createRewardPack.violations.0.path")).isEqualTo(listOf("content", "0", "packContent", "packId"))
    }

    @Test
    fun `a pack referenced from another pack's json cannot be deleted`() {
        val inner = pack("inner")
        pack("outer", listOf(inner))
        val r = graphql.execute("mutation { deleteRewardPack(input: { id: \"$inner\", expectedVersion: 0 }) { __typename ... on HasReferences { references { type field count } } } }")
        assertThat(r.get("deleteRewardPack.__typename")).isEqualTo("HasReferences")
        assertThat(r.get("deleteRewardPack.references.0.type")).isEqualTo("RewardPack")
        assertThat(r.get("deleteRewardPack.references.0.field")).isEqualTo("content")
    }

    @Test
    fun `packs may not contain each other in a cycle`() {
        val a = pack("a")
        val b = pack("b", listOf(a))
        val r = graphql.execute(
            "mutation(\$i: UpdateRewardPackInput!) { updateRewardPack(id: \"$a\", expectedVersion: 0, input: \$i) { __typename ... on ValidationFailed { violations { code } } } }",
            mapOf("i" to mapOf("content" to listOf(mapOf("packContent" to mapOf("packId" to b))))),
        )
        assertThat(r.get("updateRewardPack.__typename")).isEqualTo("ValidationFailed")
        assertThat(r.get("updateRewardPack.violations.0.code")).isEqualTo("reference.cycle")
    }

    @Test
    fun `a domain exception thrown by a hook becomes the union member`() {
        val frozen = category("frozen")
        val r = graphql.execute(
            "mutation(\$i: CreateProductInput!) { createProduct(input: \$i) { __typename ... on CategoryFrozen { category } } }",
            mapOf("i" to mapOf("title" to "x", "categoryId" to frozen)),
        )
        assertThat(r.get("createProduct.__typename")).isEqualTo("CategoryFrozen")
        assertThat(r.get("createProduct.category")).isEqualTo("frozen")
        assertThat(graphql.execute("{ products { totalCount } }").get("products.totalCount")).isEqualTo(0)
    }

    @Test
    fun `an entity action runs with the version check and its own rules`() {
        val p = product("sale", category("actions"))
        val ok = graphql.execute("mutation { discountProduct(input: { id: \"$p\", percent: 50, expectedVersion: 0 }) { __typename ... on Product { price version } } }")
        assertThat(ok.get("discountProduct.__typename")).isEqualTo("Product")
        assertThat(ok.get("discountProduct.price")).isEqualTo(50)
        assertThat(ok.get("discountProduct.version")).isEqualTo(1)

        val stale = graphql.execute("mutation { discountProduct(input: { id: \"$p\", percent: 10, expectedVersion: 0 }) { __typename } }")
        assertThat(stale.get("discountProduct.__typename")).isEqualTo("VersionConflict")
        val bad = graphql.execute("mutation { discountProduct(input: { id: \"$p\", percent: 500 }) { __typename ... on ValidationFailed { violations { path } } } }")
        assertThat(bad.get("discountProduct.__typename")).isEqualTo("ValidationFailed")
    }

    @Test
    fun `a global action reports its domain error`() {
        val wallet = graphql.execute("mutation { createWallet(input: { balance: 10 }) { ... on Wallet { id } } }").get("createWallet.id") as String
        val poor = graphql.execute("mutation { chargeWallet(input: { id: \"$wallet\", amount: 50 }) { __typename } }")
        assertThat(poor.get("chargeWallet.__typename")).isEqualTo("NoMoney")
        val ok = graphql.execute("mutation { chargeWallet(input: { id: \"$wallet\", amount: 4 }) { __typename ... on Wallet { balance } } }")
        assertThat(ok.get("chargeWallet.balance")).isEqualTo(6)
    }

    @Test
    fun `bulk update changes everything or nothing`() {
        val a = category("bulk-a", 1)
        val b = category("bulk-b", 1)
        val update = "mutation(\$items: [BulkItemInput!]!) { bulkUpdateProductCategory(input: { items: \$items, patch: { position: 7 } }) { __typename ... on ProductCategoryBulkUpdated { items { id position } } ... on BulkFailed { items { id error { __typename code } } } } }"

        val failed = graphql.execute(update, mapOf("items" to listOf(mapOf("id" to a, "expectedVersion" to 0), mapOf("id" to b, "expectedVersion" to 5))))
        assertThat(failed.get("bulkUpdateProductCategory.__typename")).isEqualTo("BulkFailed")
        assertThat(failed.get("bulkUpdateProductCategory.items.0.id")).isEqualTo(b)
        assertThat(failed.get("bulkUpdateProductCategory.items.0.error.__typename")).isEqualTo("VersionConflict")
        assertThat(graphql.execute("{ productCategory(id: \"$a\") { position version } }").get("productCategory.position")).isEqualTo(1)

        val ok = graphql.execute(update, mapOf("items" to listOf(mapOf("id" to a, "expectedVersion" to 0), mapOf("id" to b, "expectedVersion" to 0))))
        assertThat(ok.get("bulkUpdateProductCategory.__typename")).isEqualTo("ProductCategoryBulkUpdated")
        assertThat(ok.get("bulkUpdateProductCategory.items.1.position")).isEqualTo(7)
    }
}

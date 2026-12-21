package ru.spliterash.core.example.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** A bulk update is one transaction: one Envers revision (one change group) for every record, or nothing at all. */
class BulkAuditTest : ApiTest() {
    private val bulk = "mutation(\$items: [BulkItemInput!]!) { bulkUpdateProductCategory(input: { items: \$items, patch: { position: 7 } }) { __typename ... on BulkFailed { items { id error { __typename } } } } }"

    private fun scalar(sql: String) = seed { (em.createNativeQuery(sql).singleResult as Number).toLong() }

    private fun ids() = seed { (1..20).map { newCategory("c$it").id.toString() } }

    @Test
    fun `twenty updates are one revision with one change group`() {
        val ids = ids()
        val before = scalar("select coalesce(max(rev), 0) from history.revinfo")
        val result = graphql.execute(bulk, mapOf("items" to ids.map { mapOf("id" to it, "expectedVersion" to 0) }))
        assertThat(result.get("bulkUpdateProductCategory.__typename")).describedAs(result.toString()).isEqualTo("ProductCategoryBulkUpdated")

        assertThat(scalar("select count(*) from history.revinfo where rev > $before")).isEqualTo(1)
        assertThat(scalar("select count(distinct change_group_id) from history.revinfo where rev > $before")).isEqualTo(1)
        assertThat(scalar("select count(*) from history.product_category_aud where rev > $before and revtype = 1")).isEqualTo(20)
        // The records were created by an earlier transaction, so the change group of the bulk is a new one.
        assertThat(scalar("select count(distinct change_group_id) from history.revinfo")).isGreaterThan(1)
    }

    @Test
    fun `two stale versions fail the whole bulk with BulkFailed, no revision and no change`() {
        val ids = ids()
        val before = scalar("select coalesce(max(rev), 0) from history.revinfo")
        val items = ids.mapIndexed { n, id -> mapOf("id" to id, "expectedVersion" to if (n < 2) 9 else 0) }
        val result = graphql.execute(bulk, mapOf("items" to items))
        assertThat(result.get("bulkUpdateProductCategory.__typename")).isEqualTo("BulkFailed")
        assertThat((result.get("bulkUpdateProductCategory.items") as List<*>).map { (it as Map<*, *>)["id"] }).containsExactlyInAnyOrder(ids[0], ids[1])
        assertThat(scalar("select coalesce(max(rev), 0) from history.revinfo")).isEqualTo(before)
        assertThat(scalar("select count(*) from product_category where position = 7")).isZero()
    }
}

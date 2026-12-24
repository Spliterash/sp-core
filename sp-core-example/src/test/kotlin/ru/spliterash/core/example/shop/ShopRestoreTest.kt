package ru.spliterash.core.example.shop

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import ru.spliterash.core.data.audit.ChangeGroup
import ru.spliterash.core.example.api.ApiTest
import ru.spliterash.core.example.api.ProductCategory
import ru.spliterash.core.test.GraphQlHarness
import ru.spliterash.core.test.GraphQlResult
import java.util.UUID

/** `restoreX` and `rollbackChangeGroup`: the history is undone with the rights, rules and versions of ordinary mutations. */
class ShopRestoreTest : ApiTest() {
    @Autowired lateinit var jdbc: JdbcTemplate

    private fun tier(level: Int, content: String = "c$level"): ShopTier = seed {
        val shop = Shop().also { it.name = "shop $level"; em.persist(it) }
        ShopTier().also { it.shop = shop; it.level = level; it.content = content; em.persist(it) }
    }

    private fun change(id: UUID, change: (ShopTier) -> Unit) = seed { change(em.find(ShopTier::class.java, id)) }

    /** The revisions of a tier, oldest first. */
    private fun revisions(type: String, id: UUID) = (graphql.execute("{ ${type}History(id: \"$id\") { revision } }").get("${type}History") as List<*>)
        .map { (it as Map<*, *>)["revision"].toString().toLong() }.reversed()

    private fun restore(id: UUID, revision: Long, version: Int? = null, by: GraphQlHarness = graphql): GraphQlResult =
        by.execute("mutation(\$i: RestoreShopTierInput!) { restoreShopTier(input: \$i) { __typename ... on ShopTier { id version level content } ... on VersionConflict { currentVersion } ... on ValidationFailed { violations { path code } } } }",
            mapOf("i" to mapOf("id" to id.toString(), "revision" to revision, "expectedVersion" to version)))

    private fun rollback(group: UUID) = graphql.execute("mutation { rollbackChangeGroup(input: { changeGroupId: \"$group\" }) { __typename " +
        "... on ChangeGroupRollback { affected } ... on BulkFailed { items { id error { code } } } ... on ValidationFailed { violations { code } } } }")

    @Test
    fun `a record goes back to a revision as a new change`() {
        val id = tier(1, "first").id
        change(id) { it.content = "second" }
        val conflict = restore(id, revisions("shopTier", id).first(), version = 0)
        assertThat(conflict.expectMember("VersionConflict", "restoreShopTier")).containsEntry("currentVersion", 1)

        val restored = restore(id, revisions("shopTier", id).first(), version = 1)

        assertThat(restored.expectMember("ShopTier", "restoreShopTier")).containsEntry("content", "first").containsEntry("version", 2)
        assertThat(revisions("shopTier", id)).hasSize(3)
    }

    @Test
    fun `a deleted record comes back with its id, also from the revision that deleted it`() {
        val id = tier(2, "kept").id
        graphql.execute("mutation { deleteShopTier(input: { id: \"$id\" }) { __typename } }").expectMember("Deleted", "deleteShopTier")

        val restored = restore(id, revisions("shopTier", id).last())

        assertThat(restored.expectMember("ShopTier", "restoreShopTier")).containsEntry("id", id.toString()).containsEntry("content", "kept")
        assertThat(restore(UUID.randomUUID(), 1).expectMember("ValidationFailed", "restoreShopTier")["violations"].toString()).contains("revision")
    }

    @Test
    fun `restoring needs the rights of the change it makes`() {
        val id = tier(3).id
        val (_, content) = account("content")
        val denied = restore(id, revisions("shopTier", id).first(), by = content)
        assertThat(denied.classification).isEqualTo("FORBIDDEN")
        assertThat(denied.extension("permission")).isEqualTo("ShopTier.history")
    }

    @Test
    fun `a change group is undone as a whole, with the metas`() {
        val changed = tier(4, "before")
        val item = seed { ShopItem().also { it.title = "blade"; em.persist(it) } }
        val meta = seed { ShopItemWeaponMeta().also { it.holder = em.getReference(ShopItem::class.java, item.id); it.weapon = "axe"; it.damage = 1; em.persist(it) } }
        val gone = seed { ShopItem().also { it.title = "gone"; em.persist(it) } }
        val group = UUID.randomUUID()
        val created = ChangeGroup.run(group) {
            change(changed.id) { it.content = "after" }
            seed {
                em.find(ShopItemWeaponMeta::class.java, meta.id).damage = 99
                em.remove(em.find(ShopItem::class.java, gone.id))
                ShopItem().also { it.title = "new"; em.persist(it); em.persist(ShopItemExpireMeta().also { m -> m.holder = it }) }
            }
        }

        val result = rollback(group)

        assertThat(result.expectMember("ChangeGroupRollback", "rollbackChangeGroup")).containsEntry("affected", 5)
        assertThat(jdbc.queryForObject("select content from shop_tier where id = ?", String::class.java, changed.id)).isEqualTo("before")
        assertThat(jdbc.queryForObject("select damage from shop_item_weapon_meta", Int::class.java)).isEqualTo(1)
        assertThat(jdbc.queryForList("select id from shop_item", UUID::class.java)).containsExactlyInAnyOrder(item.id, gone.id).doesNotContain(created.id)
        assertThat(jdbc.queryForObject("select count(*) from shop_item_expire_meta", Int::class.java)).isEqualTo(0)
    }

    @Test
    fun `a record changed after the group keeps the whole group, and an unknown group is refused`() {
        val (a, b) = tier(5, "a") to tier(6, "b")
        val group = UUID.randomUUID()
        ChangeGroup.run(group) { change(a.id) { it.content = "x" }; change(b.id) { it.content = "x" } }
        change(b.id) { it.content = "later" }

        assertThat(rollback(group).get("rollbackChangeGroup.__typename")).isEqualTo("VersionConflict")
        assertThat(jdbc.queryForObject("select content from shop_tier where id = ?", String::class.java, a.id)).isEqualTo("x")
        rollback(UUID.randomUUID()).expectMember("ValidationFailed", "rollbackChangeGroup")
        val (_, content) = account("content")
        assertThat(content.execute("mutation { rollbackChangeGroup(input: { changeGroupId: \"$group\" }) { __typename } }").extension("permission")).isEqualTo("global.rollbackChangeGroup")
    }

    @Test
    fun `a created record that is referenced now keeps the whole group`() {
        val tier = tier(7, "before")
        val group = UUID.randomUUID()
        val category = ChangeGroup.run(group) {
            change(tier.id) { it.content = "after" }
            seed { newCategory("made by the group") }
        }
        seed { newProduct("later", 1, em.getReference(ProductCategory::class.java, category.id)) }

        assertThat(rollback(group).get("rollbackChangeGroup.__typename")).isEqualTo("HasReferences")
        assertThat(jdbc.queryForObject("select content from shop_tier where id = ?", String::class.java, tier.id)).isEqualTo("after")
        assertThat(jdbc.queryForObject("select count(*) from product_category", Int::class.java)).isEqualTo(1)
    }

    @Test
    fun `the history of a list takes the same statements whatever its length`() {
        repeat(6) { n -> tier(10 + n).also { t -> repeat(3) { i -> change(t.id) { it.content = "v$i" } } } }
        val statistics = em.entityManagerFactory.unwrap(org.hibernate.SessionFactory::class.java).statistics.also { it.isStatisticsEnabled = true }
        fun statements(first: Int): Long {
            val before = statistics.prepareStatementCount
            val result = graphql.execute("{ shopTiers(first: $first, orderBy: [{ level: ASC }]) { nodes { history(offset: 1, limit: 2) { kind snapshot { content } } } } }")
            assertThat(result.errors).isEmpty()
            for (n in 0 until first) assertThat((0..1).map { result.get("shopTiers.nodes.$n.history.$it.snapshot.content") }).containsExactly("v1", "v0")
            return statistics.prepareStatementCount - before
        }
        assertThat(statements(6)).isEqualTo(statements(2))
    }

    @Test
    fun `a state the rules no longer allow is refused and changes nothing`() {
        val id = tier(20, "").id
        change(id) { it.content = "fixed" }
        val failed = restore(id, revisions("shopTier", id).first()).expectMember("ValidationFailed", "restoreShopTier")
        assertThat(failed["violations"].toString()).contains("content")
        assertThat(jdbc.queryForObject("select content from shop_tier where id = ?", String::class.java, id)).isEqualTo("fixed")
        graphql.execute("mutation { deleteShopTier(input: { id: \"$id\" }) { __typename } }").expectMember("Deleted", "deleteShopTier")
        restore(id, revisions("shopTier", id).first()).expectMember("ValidationFailed", "restoreShopTier")
        assertThat(jdbc.queryForObject("select count(*) from shop_tier", Int::class.java)).isEqualTo(0)
    }

    @Test
    fun `a field that was empty and is required now is a violation`() {
        val id = tier(21, "text").id
        change(id) { it.content = "new" }
        val first = revisions("shopTier", id).first()
        jdbc.update("update history.shop_tier_aud set content = null where rev = ?", first)
        assertThat(restore(id, first).expectMember("ValidationFailed", "restoreShopTier")["violations"].toString()).contains("content")

        val item = seed { ShopItem().also { it.title = "old"; em.persist(it) } }.id
        seed { em.find(ShopItem::class.java, item).title = "new" }
        jdbc.update("update history.shop_item_aud set title = null where id = ? and revtype = 0", item)
        val untold = graphql.execute("mutation { restoreShopItem(input: { id: \"$item\", revision: ${revisions("shopItem", item).first()} }) { __typename ... on ValidationFailed { violations { path } } } }")
        assertThat(untold.expectMember("ValidationFailed", "restoreShopItem")["violations"].toString()).describedAs("no rule names the field").contains("title")

        jdbc.update("update history.shop_tier_aud set content = 'text', level = null where rev = ?", first)
        assertThat(restore(id, first).expectMember("ValidationFailed", "restoreShopTier")["violations"].toString()).describedAs("not a silent 0").contains("level")
    }

    @Test
    fun `the rules of a meta hold in the rollback of a group`() {
        val item = seed { ShopItem().also { it.title = "blade"; em.persist(it) } }
        val meta = seed { ShopItemWeaponMeta().also { it.holder = em.getReference(ShopItem::class.java, item.id); it.weapon = " "; em.persist(it) } }
        val group = UUID.randomUUID()
        ChangeGroup.run(group) { seed { em.find(ShopItemWeaponMeta::class.java, meta.id).weapon = "axe" } }
        val failed = rollback(group).expectMember("BulkFailed", "rollbackChangeGroup")
        assertThat(failed["items"].toString()).contains(meta.id.toString(), "VALIDATION")
        assertThat(jdbc.queryForObject("select weapon from shop_item_weapon_meta", String::class.java)).isEqualTo("axe")
    }
}

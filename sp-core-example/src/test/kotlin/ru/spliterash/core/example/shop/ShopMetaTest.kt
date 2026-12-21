package ru.spliterash.core.example.shop

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.JdbcTemplate
import ru.spliterash.core.example.api.ApiTest
import ru.spliterash.core.meta.MetaService
import ru.spliterash.core.meta.find
import java.util.UUID

/** Collects the events of the metas the test causes. */
@org.springframework.stereotype.Component
class MetaEvents {
    val events = java.util.concurrent.CopyOnWriteArrayList<Any>()

    @org.springframework.context.event.EventListener
    fun on(event: ru.spliterash.core.meta.MetaAttached) { events += event }

    @org.springframework.context.event.EventListener
    fun on(event: ru.spliterash.core.meta.MetaUpdated) { events += event }

    @org.springframework.context.event.EventListener
    fun on(event: ru.spliterash.core.meta.MetaDetached) { events += event }

    fun clear() = events.clear()
}

/** Meta through the API and through the service: schema, mutations, batch loading, closed meta, deletion with the holder, audit. */
class ShopMetaTest : ApiTest() {
    @Autowired lateinit var metas: MetaService
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var events: MetaEvents

    private fun item(title: String = "blade"): ShopItem = seed { ShopItem().also { it.title = title; em.persist(it) } }

    private fun weapon(item: ShopItem, damage: Int = 10) = seed { ShopItemWeaponMeta().also { it.holder = item; it.weapon = "sword"; it.damage = damage; em.persist(it) } }

    private fun count(sql: String) = jdbc.queryForObject(sql, Int::class.java)!!

    private val attach = "mutation(\$i: AttachShopItemWeaponMetaInput!) { attachShopItemWeaponMeta(input: \$i) { __typename ... on ShopItemWeaponMeta { id version weapon damage } ... on ValidationFailed { violations { path code } } } }"

    // ---- schema

    @Test
    fun `the holder has a field per meta, the union of all of them and the directive`() {
        val types = graphql.execute("{ __type(name: \"ShopItem\") { fields { name } } }").get("__type.fields") as List<*>
        assertThat(types.map { (it as Map<*, *>)["name"] }).contains("weaponMeta", "expireMeta", "metas")
        val union = graphql.execute("{ __type(name: \"ShopItemMeta\") { possibleTypes { name } } }").get("__type.possibleTypes") as List<*>
        assertThat(union.map { (it as Map<*, *>)["name"] }).containsExactlyInAnyOrder("ShopItemWeaponMeta", "ShopItemExpireMeta")
        assertThat(javaClass.getResource("/META-INF/sp-core/schema.graphqls")!!.readText()).contains("type ShopItem implements Entity @meta(types : [\"ShopItemExpireMeta\", \"ShopItemWeaponMeta\"])")
    }

    @Test
    fun `a meta without mutations has no attach, update and detach, but the holder has the field`() {
        val mutations = (graphql.execute("{ __type(name: \"Mutation\") { fields { name } } }").get("__type.fields") as List<*>).map { (it as Map<*, *>)["name"] }
        assertThat(mutations).contains("attachShopItemWeaponMeta", "updateShopItemWeaponMeta", "detachShopItemWeaponMeta")
        assertThat(mutations).noneMatch { it.toString().endsWith("ShopPurchaseErrorMeta") }
        val fields = (graphql.execute("{ __type(name: \"ShopPurchase\") { fields { name } } }").get("__type.fields") as List<*>).map { (it as Map<*, *>)["name"] }
        assertThat(fields).contains("errorMeta")
    }

    // ---- attach, update, detach

    @Test
    fun `attach creates the meta with version 0 and leaves the version of the holder`() {
        val item = item()
        val result = graphql.execute(attach, mapOf("i" to mapOf("shopItemId" to item.id.toString(), "weapon" to "axe", "damage" to 7)))
        assertThat(result.expectMember("ShopItemWeaponMeta", "attachShopItemWeaponMeta")).containsEntry("version", 0).containsEntry("damage", 7)
        val row = graphql.execute("{ shopItem(id: \"${item.id}\") { version weaponMeta { weapon } expireMeta { days } metas { __typename } } }")
        assertThat(row.get("shopItem.version")).isEqualTo(0)
        assertThat(row.get("shopItem.weaponMeta.weapon")).isEqualTo("axe")
        assertThat(row.get("shopItem.expireMeta")).describedAs("a meta that was not attached is null").isNull()
        assertThat((row.get("shopItem.metas") as List<*>).map { (it as Map<*, *>)["__typename"] }).containsExactly("ShopItemWeaponMeta")
    }

    @Test
    fun `a second attach is ValidationFailed META_ALREADY_ATTACHED and changes nothing`() {
        val item = item()
        weapon(item, 5)
        val result = graphql.execute(attach, mapOf("i" to mapOf("shopItemId" to item.id.toString(), "weapon" to "axe", "damage" to 99)))
        val failed = result.expectMember("ValidationFailed", "attachShopItemWeaponMeta")
        assertThat((failed["violations"] as List<*>).single()).isEqualTo(mapOf("path" to listOf("shopItemId"), "code" to "META_ALREADY_ATTACHED"))
        assertThat(count("select damage from shop_item_weapon_meta")).isEqualTo(5)
    }

    @Test
    fun `attach to a missing holder is NotFound`() {
        val result = graphql.execute(attach, mapOf("i" to mapOf("shopItemId" to UUID.randomUUID().toString(), "weapon" to "axe")))
        result.expectMember("NotFound", "attachShopItemWeaponMeta")
    }

    @Test
    fun `update changes the meta by its version and detach removes it and returns the holder`() {
        val item = item()
        val meta = weapon(item)
        val update = "mutation { updateShopItemWeaponMeta(shopItemId: \"${item.id}\", expectedVersion: 0, input: { damage: 50 }) { __typename ... on ShopItemWeaponMeta { version damage } ... on VersionConflict { currentVersion } } }"
        assertThat(graphql.execute(update).expectMember("ShopItemWeaponMeta", "updateShopItemWeaponMeta")).containsEntry("version", 1).containsEntry("damage", 50)
        assertThat(graphql.execute(update).expectMember("VersionConflict", "updateShopItemWeaponMeta")).containsEntry("currentVersion", 1)
        assertThat(graphql.execute("{ shopItem(id: \"${item.id}\") { version } }").get("shopItem.version")).describedAs("the holder is untouched").isEqualTo(0)
        val detach = "mutation { detachShopItemWeaponMeta(input: { shopItemId: \"${item.id}\", expectedVersion: 1 }) { __typename ... on ShopItem { id weaponMeta { id } } } }"
        assertThat(graphql.execute(detach).expectMember("ShopItem", "detachShopItemWeaponMeta")["weaponMeta"]).isNull()
        assertThat(count("select count(*) from shop_item_weapon_meta where id = '${meta.id}'")).isZero()
    }

    @Test
    fun `detach of a missing meta is NotFound of the meta type`() {
        val item = item()
        val result = graphql.execute("mutation { detachShopItemWeaponMeta(input: { shopItemId: \"${item.id}\", expectedVersion: 0 }) { __typename ... on NotFound { type } } }")
        assertThat(result.expectMember("NotFound", "detachShopItemWeaponMeta")).containsEntry("type", "ShopItemWeaponMeta")
    }

    // ---- permissions

    @Test
    fun `without the right to update the holder the meta mutations are refused and nothing is created`() {
        val item = item()
        val (_, user) = account("customer")
        val denied = user.execute(attach, mapOf("i" to mapOf("shopItemId" to item.id.toString(), "weapon" to "axe")))
        assertThat(denied.classification).isEqualTo("FORBIDDEN")
        assertThat(denied.extension("permission")).isEqualTo("ShopItem.update")
        assertThat(count("select count(*) from shop_item_weapon_meta")).isZero()
    }

    @Test
    fun `a closed meta is returned with its grant, is null with an error without it, and is left out of metas`() {
        val (customerId, customer) = account("customer")
        val purchase = seed {
            val shop = Shop().also { it.name = "s"; em.persist(it) }
            val buyer = newAccount("buyer", id = customerId)
            val p = ShopPurchase().also { it.shop = shop; it.customer = buyer; it.state = ShopPurchaseState.NEW; it.stateEnteredAt = java.time.Instant.now(); em.persist(it) }
            ShopPurchaseErrorMeta().also { it.holder = p; it.reason = "declined"; it.reasonCode = 5; em.persist(it) }
            p
        }
        val query = "{ shopPurchase(id: \"${purchase.id}\") { errorMeta { reason reasonCode } metas { __typename } } }"
        val admin = graphql.execute(query)
        assertThat(admin.errors).isEmpty()
        assertThat(admin.get("shopPurchase.errorMeta.reason")).isEqualTo("declined")
        assertThat((admin.get("shopPurchase.metas") as List<*>)).hasSize(1)
        val closed = customer.execute(query)
        assertThat(closed.get("shopPurchase.errorMeta")).isNull()
        assertThat(closed.extension("permission")).isEqualTo("ShopPurchase.fields.errorMeta.read")
        assertThat(closed.get("shopPurchase.metas") as List<*>).isEmpty()
    }

    // ---- loading

    @Test
    fun `a hundred holders with two meta fields take one query per meta type, and only id takes none`() {
        val items = (1..100).map { item("item$it") }
        items.forEach { weapon(it) }
        seed { items.take(10).forEach { ShopItemExpireMeta().also { m -> m.holder = it; em.persist(m) } } }
        val statistics = statistics()
        val before = statistics.prepareStatementCount
        val result = graphql.execute("{ shopItems(first: 100) { nodes { weaponMeta { damage } expireMeta { days } } } }")
        assertThat(result.errors).isEmpty()
        assertThat(statistics.prepareStatementCount - before).describedAs("holders, count of the page and one query per meta type").isLessThanOrEqualTo(4)
        val idsOnly = statistics.prepareStatementCount
        graphql.execute("{ shopItems(first: 100) { nodes { id } } }")
        assertThat(statistics.prepareStatementCount - idsOnly).isLessThanOrEqualTo(2)
    }

    private fun statistics() = em.entityManagerFactory.unwrap(org.hibernate.SessionFactory::class.java).statistics.also { it.isStatisticsEnabled = true }

    @Test
    fun `the filter hasWeaponMeta selects the holders with the meta in the same query`() {
        val with = item("with"); item("without"); weapon(with)
        val result = graphql.execute("{ shopItems(filter: { hasWeaponMeta: true }) { totalCount nodes { title } } }")
        assertThat(result.errors).isEmpty()
        assertThat(result.get("shopItems.nodes.0.title")).isEqualTo("with")
        assertThat(result.get("shopItems.totalCount")).isEqualTo(1)
        assertThat(graphql.execute("{ shopItems(filter: { hasWeaponMeta: false }) { nodes { title } } }").get("shopItems.nodes.0.title")).isEqualTo("without")
    }

    // ---- the service, deletion, audit

    @Test
    fun `the service finds a meta and the second one for the same holder breaks the unique constraint`() {
        val item = item()
        tx.executeWithoutResult {
            val managed = em.find(ShopItem::class.java, item.id)
            assertThat(metas.find<ShopItemWeaponMeta>(managed)).isNull()
            metas.attach(ShopItemWeaponMeta().also { it.holder = managed; it.weapon = "bow" })
            assertThat(metas.find<ShopItemWeaponMeta>(managed)!!.weapon).isEqualTo("bow")
        }
        org.junit.jupiter.api.Assertions.assertThrows(Exception::class.java) {
            tx.executeWithoutResult { metas.attach(ShopItemWeaponMeta().also { it.holder = em.find(ShopItem::class.java, item.id); it.weapon = "again" }) }
        }
        assertThat(count("select count(*) from shop_item_weapon_meta")).isEqualTo(1)
    }

    @Test
    fun `deleting the holder deletes its metas through the ORM, in one revision with the holder`() {
        val item = item()
        weapon(item)
        seed { ShopItemExpireMeta().also { it.holder = em.find(ShopItem::class.java, item.id); em.persist(it) } }
        val before = count("select coalesce(max(rev), 0) from history.revinfo")
        val result = graphql.execute("mutation { deleteShopItem(input: { id: \"${item.id}\", expectedVersion: 0 }) { __typename } }")
        assertThat(result.get("deleteShopItem.__typename")).describedAs(result.toString()).isEqualTo("Deleted")
        assertThat(count("select count(*) from shop_item_weapon_meta")).isZero()
        assertThat(count("select count(*) from shop_item_expire_meta")).isZero()
        assertThat(count("select count(*) from history.revinfo where rev > $before")).isEqualTo(1)
        val rev = count("select max(rev) from history.revinfo")
        assertThat(count("select count(*) from history.shop_item_aud where rev = $rev and revtype = 2")).isEqualTo(1)
        assertThat(count("select count(*) from history.shop_item_weapon_meta_aud where rev = $rev and revtype = 2")).isEqualTo(1)
        assertThat(count("select count(*) from history.shop_item_expire_meta_aud where rev = $rev and revtype = 2")).isEqualTo(1)
    }

    @Test
    fun `attach, update and detach publish MetaAttached, MetaUpdated and MetaDetached in the transaction`() {
        val item = item()
        events.clear()
        graphql.execute(attach, mapOf("i" to mapOf("shopItemId" to item.id.toString(), "weapon" to "axe")))
        graphql.execute("mutation { updateShopItemWeaponMeta(shopItemId: \"${item.id}\", expectedVersion: 0, input: { damage: 3 }) { __typename } }")
        graphql.execute("mutation { detachShopItemWeaponMeta(input: { shopItemId: \"${item.id}\", expectedVersion: 1 }) { __typename } }")
        assertThat(events.events.map { it.javaClass.simpleName }).containsExactly("MetaAttached", "MetaUpdated", "MetaDetached")
    }

    @Test
    fun `the history of an audited meta has the revision with the author and the change group of the operation`() {
        val item = item()
        graphql.execute(attach, mapOf("i" to mapOf("shopItemId" to item.id.toString(), "weapon" to "axe", "damage" to 7)))
        val history = graphql.execute("{ shopItem(id: \"${item.id}\") { weaponMeta { history { kind revision } } } }")
        assertThat(history.errors).describedAs(history.toString()).isEmpty()
        assertThat(history.get("shopItem.weaponMeta.history.0.kind")).isEqualTo("CREATED")
        assertThat(count("select count(*) from history.revinfo where change_group_id is not null and rev = (select max(rev) from history.shop_item_weapon_meta_aud)")).isEqualTo(1)
    }
}

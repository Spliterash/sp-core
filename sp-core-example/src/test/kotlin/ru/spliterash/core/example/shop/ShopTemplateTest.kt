package ru.spliterash.core.example.shop

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import ru.spliterash.core.example.api.ApiTest
import ru.spliterash.core.example.api.CountingAuthor
import ru.spliterash.core.test.GraphQlHarness
import ru.spliterash.core.test.GraphQlResult
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Templates through the API: model, overrides, plan and apply. */
class ShopTemplateTest : ApiTest() {
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var meters: io.micrometer.core.instrument.MeterRegistry
    @Autowired lateinit var author: CountingAuthor

    private fun shop(name: String = "main"): Shop = seed { Shop().also { it.name = name; em.persist(it) } }

    private fun scalar(sql: String, vararg args: Any?) = jdbc.queryForObject(sql, Int::class.java, *args)!!

    private fun text(sql: String, vararg args: Any?): String = jdbc.queryForObject(sql, String::class.java, *args)!!

    private fun statistics() = em.entityManagerFactory.unwrap(org.hibernate.SessionFactory::class.java).statistics.also { it.isStatisticsEnabled = true }

    private fun `as`(h: GraphQlHarness, document: String, variables: Map<String, Any?> = emptyMap()) = h.execute(document, variables)

    // ---- instances

    private val createRepeat = "mutation(\$i: CreateShopTierRepeatTemplateInstanceInput!) { createShopTierRepeatTemplateInstance(input: \$i) { __typename ... on ShopTierRepeatTemplateInstance { id version status } ... on ValidationFailed { violations { path code } } } }"

    private fun repeatParams(shop: Shop, start: Int = 1, end: Int = 9, period: Int = 4, content: String = "gold") =
        mapOf("shopId" to shop.id.toString(), "startLevel" to start, "endLevel" to end, "period" to period, "content" to content)

    private fun repeat(shop: Shop, start: Int = 1, end: Int = 9, period: Int = 4, content: String = "gold"): String {
        val r = graphql.execute(createRepeat, mapOf("i" to mapOf("params" to repeatParams(shop, start, end, period, content))))
        check(r.get("createShopTierRepeatTemplateInstance.__typename") == "ShopTierRepeatTemplateInstance") { r.toString() }
        return r.get("createShopTierRepeatTemplateInstance.id") as String
    }

    private fun expire(shop: Shop, levels: List<Int>, content: String = "silver"): String {
        val r = graphql.execute(
            "mutation(\$i: CreateShopTierExpireTemplateInstanceInput!) { createShopTierExpireTemplateInstance(input: \$i) { __typename ... on ShopTierExpireTemplateInstance { id } ... on ValidationFailed { violations { path code } } } }",
            mapOf("i" to mapOf("params" to mapOf("shopId" to shop.id.toString(), "levels" to levels, "content" to content))),
        )
        check(r.get("createShopTierExpireTemplateInstance.__typename") == "ShopTierExpireTemplateInstance") { r.toString() }
        return r.get("createShopTierExpireTemplateInstance.id") as String
    }

    private fun kit(count: Int = 2): String {
        val r = graphql.execute(
            "mutation(\$i: CreateShopItemKitTemplateInstanceInput!) { createShopItemKitTemplateInstance(input: \$i) { __typename ... on ShopItemKitTemplateInstance { id } ... on ValidationFailed { violations { path code } } } }",
            mapOf("i" to mapOf("params" to mapOf("prefix" to "kit", "count" to count))),
        )
        check(r.get("createShopItemKitTemplateInstance.__typename") == "ShopItemKitTemplateInstance") { r.toString() }
        return r.get("createShopItemKitTemplateInstance.id") as String
    }

    private fun instanceVersion(id: String) = scalar("select version from template_instance where id = ?::uuid", id)

    private fun status(id: String) = text("select status from template_instance where id = ?::uuid", id)

    // ---- plan and apply

    private fun plan(id: String, h: GraphQlHarness = graphql) =
        h.execute("{ templatePlan(instanceId: \"$id\") { fingerprint unchangedCount items { key type id action reason occupantId changes { field from to overridden } } } }")

    @Suppress("UNCHECKED_CAST")
    private fun planItems(r: GraphQlResult) = r.get("templatePlan.items") as List<Map<String, Any?>>

    private fun item(r: GraphQlResult, key: String) = planItems(r).single { it["key"] == key }

    private fun fingerprint(id: String) = plan(id).get("templatePlan.fingerprint") as String

    private fun applyDocument(id: String, fingerprint: String, items: String = "") =
        "mutation { applyTemplate(input: { instanceId: \"$id\", fingerprint: \"$fingerprint\"${if (items.isEmpty()) "" else ", items: [$items]"} }) { __typename ... on TemplateApplied { created updated deleted skipped instance { status } } ... on ValidationFailed { violations { path code } } } }"

    private fun apply(id: String, fingerprint: String = fingerprint(id), items: String = "", h: GraphQlHarness = graphql) = h.execute(applyDocument(id, fingerprint, items))

    private fun applied(id: String, items: String = ""): Map<String, Any?> = apply(id, items = items).expectMember("TemplateApplied", "applyTemplate")

    // ---- tiers

    private fun tierId(level: Int) = text("select id::text from shop_tier where level = ?", level)

    private fun tierVersion(level: Int) = scalar("select version from shop_tier where level = ?", level)

    private fun content(level: Int) = text("select content from shop_tier where level = ?", level)

    private fun overrides(level: Int) = text("select coalesce(array_to_string(template_overrides, ','), '') from shop_tier where level = ?", level)

    private fun tiers() = scalar("select count(*) from shop_tier")

    private fun updateTier(level: Int, input: String, h: GraphQlHarness = graphql) =
        h.execute("mutation { updateShopTier(id: \"${tierId(level)}\", expectedVersion: ${tierVersion(level)}, input: { $input }) { __typename ... on ValidationFailed { violations { path code } } } }")

    private fun manualTier(shop: Shop, level: Int, content: String = "manual", condition: String? = "none"): ShopTier =
        seed { ShopTier().also { it.shop = shop; it.level = level; it.content = content; it.condition = condition; em.persist(it) } }

    // ---- template-model

    @Test
    fun `every template has its settings with the defaults after the start`() {
        repeat(2) { ctx.getBeansOfType(ru.spliterash.core.data.seed.SpCoreSeed::class.java).values.forEach { it.seed() } }
        assertThat(scalar("select count(*) from template_settings")).isEqualTo(3)
        val settings = graphql.execute("{ shopTierRepeatTemplateSettingsList { nodes { id version settings { condition } } } }")
        assertThat(settings.get("shopTierRepeatTemplateSettingsList.nodes.0.settings.condition")).isEqualTo("none")
        assertThat(settings.get("shopTierRepeatTemplateSettingsList.nodes.0.version")).isEqualTo(0)
    }

    @Test
    fun `an instance is created never applied and writes none of its entities`() {
        val id = repeat(shop())
        assertThat(status(id)).isEqualTo("NEVER_APPLIED")
        assertThat(tiers()).isZero()
    }

    @Test
    fun `a zero period is a violation of params period and a missing reference of params shopId`() {
        val s = shop()
        val bad = graphql.execute(createRepeat, mapOf("i" to mapOf("params" to repeatParams(s, period = 0))))
        assertThat(bad.get("createShopTierRepeatTemplateInstance.__typename")).isEqualTo("ValidationFailed")
        assertThat(bad.get("createShopTierRepeatTemplateInstance.violations.0.path")).isEqualTo(listOf("params", "period"))
        val missing = graphql.execute(createRepeat, mapOf("i" to mapOf("params" to repeatParams(s) + ("shopId" to java.util.UUID.randomUUID().toString()))))
        assertThat(missing.get("createShopTierRepeatTemplateInstance.violations.0.path")).isEqualTo(listOf("params", "shopId"))
        assertThat(scalar("select count(*) from template_instance")).isZero()
    }

    @Test
    fun `the keys do not depend on the order, a longer range only adds nodes`() {
        val s = shop()
        val id = repeat(s, end = 9)
        applied(id)
        graphql.execute("mutation { updateShopTierRepeatTemplateInstance(id: \"$id\", expectedVersion: ${instanceVersion(id)}, input: { params: { shopId: \"${s.id}\", startLevel: 1, period: 4, endLevel: 17, content: \"gold\" } }) { __typename } }")
        val plan = plan(id)
        assertThat(planItems(plan).map { it["key"] to it["action"] }).containsExactlyInAnyOrder("level:13" to "CREATE", "level:17" to "CREATE")
        assertThat(plan.get("templatePlan.unchangedCount")).isEqualTo(3)
    }

    @Test
    fun `changing the settings makes every applied instance of the template stale in one change group`() {
        val s = shop()
        val a = repeat(s, 1, 5, 4)
        val b = repeat(s, 2, 6, 4)
        applied(a); applied(b)
        assertThat(status(a)).isEqualTo("UP_TO_DATE")
        val row = graphql.execute("{ shopTierRepeatTemplateSettingsList { nodes { id version } } }")
        val id = row.get("shopTierRepeatTemplateSettingsList.nodes.0.id")
        val revBefore = scalar("select coalesce(max(rev), 0) from history.revinfo")
        val result = graphql.execute("mutation { updateShopTierRepeatTemplateSettings(id: \"$id\", expectedVersion: 0, input: { settings: { condition: \"vip\" } }) { __typename } }")
        assertThat(result.get("updateShopTierRepeatTemplateSettings.__typename")).isEqualTo("ShopTierRepeatTemplateSettings")
        assertThat(status(a)).isEqualTo("STALE")
        assertThat(status(b)).isEqualTo("STALE")
        assertThat(scalar("select count(distinct change_group_id) from history.revinfo where rev > ?", revBefore)).isEqualTo(1)
        assertThat(plan(a).get("templatePlan.items.0.changes.0.to")).isEqualTo("\"vip\"")
    }

    @Test
    fun `a manual edit of a generated entity leaves the status and shows as an override`() {
        val id = repeat(shop())
        applied(id)
        assertThat(updateTier(1, "content: \"copper\"").get("updateShopTier.__typename")).isEqualTo("ShopTier")
        assertThat(status(id)).isEqualTo("UP_TO_DATE")
        assertThat(overrides(1)).isEqualTo("content")
    }

    @Test
    fun `a new revision of a template in the code makes the applied instances stale on the start`() {
        val id = repeat(shop())
        applied(id)
        jdbc.update("update template_instance set applied_revision = 0 where id = ?::uuid", id)
        val staleness = ru.spliterash.core.templates.TemplateStaleness::class.java
        val bean = ctx.getBean(staleness)
        tx.executeWithoutResult { bean.revisionsChanged() }
        assertThat(status(id)).isEqualTo("STALE")
    }

    @Autowired lateinit var ctx: org.springframework.context.ApplicationContext

    @Test
    fun `an unknown template in the database stops the start`() {
        // Hibernate checks the discriminator in the database; a template that was removed from the code leaves rows the check of an older schema allowed.
        jdbc.execute("alter table template_settings drop constraint template_settings_template_check")
        jdbc.update("insert into template_settings(id, version, created_at, updated_at, template, data) select gen_random_uuid(), 0, now(), now(), 'Gone', '{}'::jsonb")
        val bean = ctx.getBean(ru.spliterash.core.templates.TemplateStaleness::class.java)
        try {
            assertThat(org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException::class.java) { tx.executeWithoutResult { bean.requireKnownTemplates() } }.message).contains("Gone")
        } finally {
            jdbc.update("delete from template_settings where template = 'Gone'")
            jdbc.execute("alter table template_settings add constraint template_settings_template_check check (template in ('ShopItemKit', 'ShopTierExpire', 'ShopTierRepeat'))")
        }
    }

    @Test
    fun `deleting an instance with UNLINK keeps the tiers without the template`() {
        val id = repeat(shop())
        applied(id)
        val result = graphql.execute("mutation { deleteShopTierRepeatTemplateInstance(input: { id: \"$id\", mode: UNLINK }) { __typename } }")
        assertThat(result.get("deleteShopTierRepeatTemplateInstance.__typename")).isEqualTo("ShopTierRepeatTemplateInstance")
        assertThat(scalar("select count(*) from template_instance")).isZero()
        assertThat(tiers()).isEqualTo(3)
        assertThat(scalar("select count(*) from shop_tier where template_instance_id is not null or template_key is not null")).isZero()
    }

    @Test
    fun `deleting an instance with DELETE_GENERATED is a TemplateConflict while a tier has overrides, and deletes them otherwise`() {
        val id = repeat(shop())
        applied(id)
        updateTier(5, "content: \"copper\"")
        val conflict = graphql.execute("mutation { deleteShopTierRepeatTemplateInstance(input: { id: \"$id\", mode: DELETE_GENERATED }) { __typename ... on TemplateConflict { keys } } }")
        assertThat(conflict.get("deleteShopTierRepeatTemplateInstance.__typename")).isEqualTo("TemplateConflict")
        assertThat(conflict.get("deleteShopTierRepeatTemplateInstance.keys")).isEqualTo(listOf("level:5"))
        assertThat(tiers()).isEqualTo(3)
        assertThat(scalar("select count(*) from template_instance")).isEqualTo(1)
        graphql.execute("mutation { revertShopTierToTemplate(input: { id: \"${tierId(5)}\", expectedVersion: ${tierVersion(5)} }) { __typename } }")
        val done = graphql.execute("mutation { deleteShopTierRepeatTemplateInstance(input: { id: \"$id\", mode: DELETE_GENERATED }) { __typename } }")
        assertThat(done.get("deleteShopTierRepeatTemplateInstance.__typename")).isEqualTo("ShopTierRepeatTemplateInstance")
        assertThat(tiers()).isZero()
    }

    @Test
    fun `the schema of a template has its types, the connection and the directive`() {
        val schema = javaClass.getResource("/META-INF/sp-core/schema.graphqls")!!.readText()
        assertThat(schema).contains(
            "type ShopTierRepeatTemplateParams ", "input ShopTierRepeatTemplateParamsInput ", "type ShopTierRepeatTemplateSettings implements Entity",
            "type ShopTierRepeatTemplateInstance implements Entity & TemplateInstance", "generatedShopTiers(", "type ShopTier implements Entity @templated(templates : [\"ShopTierExpire\", \"ShopTierRepeat\"])",
        )
    }

    @Test
    fun `a user without apply gets an access error and no plan`() {
        val id = repeat(shop())
        val (_, user) = account("content")
        val result = plan(id, user)
        assertThat(result.get("templatePlan")).isNull()
        assertThat(result.extension("classification")).describedAs(result.toString()).isEqualTo("FORBIDDEN")
    }

    @Test
    fun `the generated tiers of an instance are its connection`() {
        val id = repeat(shop())
        applied(id)
        val r = graphql.execute("{ shopTierRepeatTemplateInstance(id: \"$id\") { generatedShopTiers { nodes { level templateLink { key } } } } }")
        assertThat(r.get("shopTierRepeatTemplateInstance.generatedShopTiers.nodes") as List<*>?).describedAs(r.toString()).hasSize(3)
    }

    // ---- template-overrides

    @Test
    fun `templateLink shows the key, the overrides and the value by the template`() {
        val id = repeat(shop())
        applied(id)
        updateTier(5, "content: \"copper\"")
        val r = graphql.execute("{ shopTier(id: \"${tierId(5)}\") { templateLink { key overrides instance { id } fields { field value overridden reversible } } } }")
        assertThat(r.get("shopTier.templateLink.key")).describedAs(r.toString()).isEqualTo("level:5")
        assertThat(r.get("shopTier.templateLink.overrides")).isEqualTo(listOf("content"))
        assertThat(r.get("shopTier.templateLink.instance.id")).isEqualTo(id)
        @Suppress("UNCHECKED_CAST")
        val fields = (r.get("shopTier.templateLink.fields") as List<Map<String, Any?>>).associateBy { it["field"] }
        assertThat(fields.getValue("content")).containsEntry("value", "\"gold\"").containsEntry("overridden", true).containsEntry("reversible", true)
        assertThat(fields.getValue("level")).containsEntry("overridden", false).containsEntry("reversible", false)
    }

    @Test
    fun `the filter works on the column the same for generated and manual tiers`() {
        val s = shop()
        applied(repeat(s))
        manualTier(s, 2)
        val r = graphql.execute("{ shopTiers(filter: { level: { in: [1, 2] } }) { nodes { level } } }")
        assertThat((r.get("shopTiers.nodes") as List<*>).map { (it as Map<*, *>)["level"] }).containsExactlyInAnyOrder(1, 2)
    }

    @Test
    fun `only the fields the template sets are overrides, and the version grows`() {
        applied(repeat(shop()))
        val before = tierVersion(1)
        updateTier(1, "content: \"copper\", condition: \"vip\"")
        assertThat(overrides(1).split(",")).containsExactlyInAnyOrder("content", "condition")
        assertThat(tierVersion(1)).isGreaterThan(before)
        updateTier(5, "content: \"gold\"")
        assertThat(overrides(5)).describedAs("the same value is not an override").isEmpty()
    }

    @Test
    fun `a bulk update marks the field in every one of ten tiers`() {
        val s = shop()
        applied(repeat(s, 1, 10, 1))
        val items = (1..10).joinToString(",") { "{ id: \"${tierId(it)}\", expectedVersion: ${tierVersion(it)} }" }
        val r = graphql.execute("mutation { bulkUpdateShopTier(input: { items: [$items], patch: { condition: \"bulk\" } }) { __typename } }")
        assertThat(r.get("bulkUpdateShopTier.__typename")).isEqualTo("ShopTierBulkUpdated")
        assertThat(scalar("select count(*) from shop_tier where 'condition' = any(template_overrides)")).isEqualTo(10)
    }

    @Test
    fun `ten edits of one instance read its parameters once`() {
        applied(repeat(shop(), 1, 10, 1))
        val statistics = statistics()
        val items = (1..10).joinToString(",") { "{ id: \"${tierId(it)}\", expectedVersion: ${tierVersion(it)} }" }
        val before = statistics.prepareStatementCount
        graphql.execute("mutation { bulkUpdateShopTier(input: { items: [$items], patch: { condition: \"bulk\" } }) { __typename } }")
        val bulk = statistics.prepareStatementCount - before
        val one = statistics.prepareStatementCount
        updateTier(1, "content: \"copper\"")
        val single = statistics.prepareStatementCount - one
        assertThat(bulk).describedAs("ten edits cost not ten times one").isLessThanOrEqualTo(single * 5)
    }

    // ---- meta

    private fun kitItems(): List<String> = jdbc.queryForList("select id::text from shop_item order by title", String::class.java).map { it!! }

    @Test
    fun `an edit of a field of the meta is an override weaponMeta dot field, a detached meta is weaponMeta and is not attached again`() {
        val id = kit(2)
        applied(id)
        val items = kitItems()
        val a = items[0]; val b = items[1]
        val upd = graphql.execute("mutation { updateShopItemWeaponMeta(shopItemId: \"$a\", expectedVersion: 0, input: { damage: 99 }) { __typename } }")
        assertThat(upd.get("updateShopItemWeaponMeta.__typename")).isEqualTo("ShopItemWeaponMeta")
        assertThat(text("select coalesce(array_to_string(template_overrides, ','), '') from shop_item where id = ?::uuid", a)).isEqualTo("weaponMeta.damage")
        graphql.execute("mutation { detachShopItemWeaponMeta(input: { shopItemId: \"$b\", expectedVersion: 0 }) { __typename } }")
        assertThat(text("select coalesce(array_to_string(template_overrides, ','), '') from shop_item where id = ?::uuid", b)).isEqualTo("weaponMeta")
        val plan = plan(id)
        assertThat(planItems(plan).map { it["action"] }).doesNotContain("CREATE")
        applied(id)
        assertThat(scalar("select count(*) from shop_item_weapon_meta where holder_id = ?::uuid", b)).isZero()
    }

    // revert

    @Test
    fun `a revert of one field restores it and keeps the other override`() {
        applied(repeat(shop()))
        updateTier(1, "content: \"copper\", condition: \"vip\"")
        val r = graphql.execute("mutation { revertShopTierToTemplate(input: { id: \"${tierId(1)}\", expectedVersion: ${tierVersion(1)}, fields: [\"content\"] }) { __typename } }")
        assertThat(r.get("revertShopTierToTemplate.__typename")).isEqualTo("ShopTier")
        assertThat(content(1)).isEqualTo("gold")
        assertThat(overrides(1)).isEqualTo("condition")
    }

    @Test
    fun `a revert of a field that is not overridden is TEMPLATE_FIELD_NOT_OVERRIDDEN and changes nothing`() {
        applied(repeat(shop()))
        val v = tierVersion(1)
        val r = graphql.execute("mutation { revertShopTierToTemplate(input: { id: \"${tierId(1)}\", expectedVersion: $v, fields: [\"level\"] }) { __typename ... on ValidationFailed { violations { code } } } }")
        assertThat(r.get("revertShopTierToTemplate.violations.0.code")).isEqualTo("TEMPLATE_FIELD_NOT_OVERRIDDEN")
        assertThat(tierVersion(1)).isEqualTo(v)
    }

    @Test
    fun `a revert without fields resets all the overrides of the tier`() {
        applied(repeat(shop(), 1, 30, 1))
        for (l in 1..30) updateTier(l, "content: \"c$l\"")
        val revBefore = scalar("select coalesce(max(rev), 0) from history.revinfo")
        val items = (1..30).joinToString(",") { "{ id: \"${tierId(it)}\", expectedVersion: ${tierVersion(it)} }" }
        val r = graphql.execute("mutation { bulkRevertShopTierToTemplate(input: { items: [$items] }) { __typename ... on ShopTierBulkUpdated { items { id } } } }")
        assertThat(r.get("bulkRevertShopTierToTemplate.__typename")).describedAs(r.toString()).isEqualTo("ShopTierBulkUpdated")
        assertThat(scalar("select count(*) from shop_tier where cardinality(template_overrides) > 0")).isZero()
        assertThat(scalar("select count(distinct change_group_id) from history.revinfo where rev > ?", revBefore)).isEqualTo(1)
    }

    // unlink, delete, restore

    @Test
    fun `an unlinked tier has no link, its key is excluded and the plan does not create it again`() {
        val id = repeat(shop())
        applied(id)
        val r = graphql.execute("mutation { unlinkShopTierFromTemplate(input: { id: \"${tierId(5)}\", expectedVersion: ${tierVersion(5)} }) { __typename } }")
        assertThat(r.get("unlinkShopTierFromTemplate.__typename")).isEqualTo("ShopTier")
        assertThat(graphql.execute("{ shopTier(id: \"${tierId(5)}\") { templateLink { key } } }").get("shopTier.templateLink")).isNull()
        assertThat(text("select array_to_string(excluded_keys, ',') from template_instance where id = ?::uuid", id)).isEqualTo("level:5")
        assertThat(item(plan(id), "level:5")["action"]).isEqualTo("EXCLUDED")
    }

    @Test
    fun `a deleted tier is not created again, until its key is restored`() {
        val id = repeat(shop())
        applied(id)
        graphql.execute("mutation { deleteShopTier(input: { id: \"${tierId(5)}\", expectedVersion: ${tierVersion(5)} }) { __typename } }")
        assertThat(item(plan(id), "level:5")["action"]).isEqualTo("EXCLUDED")
        applied(id)
        assertThat(tiers()).isEqualTo(2)
        val restored = graphql.execute("mutation { restoreTemplateKeys(input: { instanceId: \"$id\", expectedVersion: ${instanceVersion(id)}, keys: [\"level:5\"] }) { __typename } }")
        assertThat(restored.get("restoreTemplateKeys.__typename")).isEqualTo("TemplateKeysRestored")
        assertThat(item(plan(id), "level:5")["action"]).isEqualTo("CREATE")
    }

    // push

    @Test
    fun `a push moves the override into the parameter, the instance becomes stale and the plan changes the other tiers`() {
        val s = shop()
        val id = expire(s, listOf(1, 2, 3))
        applied(id)
        updateTier(1, "content: \"bronze\"")
        val r = graphql.execute("mutation { pushShopTierOverrideToTemplate(input: { id: \"${tierId(1)}\", expectedVersion: ${tierVersion(1)}, field: \"content\" }) { __typename ... on ValidationFailed { violations { code } } } }")
        assertThat(r.get("pushShopTierOverrideToTemplate.__typename")).isEqualTo("ShopTier")
        assertThat(text("select params ->> 'content' from template_instance where id = ?::uuid", id)).isEqualTo("bronze")
        assertThat(overrides(1)).isEmpty()
        assertThat(status(id)).isEqualTo("STALE")
        assertThat(item(plan(id), "level:2")["action"]).isEqualTo("UPDATE")
    }

    @Test
    fun `a push moves the override into the settings and makes every applied instance of the template stale`() {
        val id = kit(1)
        applied(id)
        val other = kit(1)
        val a = kitItems().first()
        graphql.execute("mutation { updateShopItemWeaponMeta(shopItemId: \"$a\", expectedVersion: 0, input: { damage: 77 }) { __typename } }")
        val r = graphql.execute("mutation { pushShopItemOverrideToTemplate(input: { id: \"$a\", expectedVersion: ${scalar("select version from shop_item where id = ?::uuid", a)}, field: \"weaponMeta.damage\" }) { __typename ... on ValidationFailed { violations { code } } } }")
        assertThat(r.get("pushShopItemOverrideToTemplate.__typename")).isEqualTo("ShopItem")
        assertThat(text("select data ->> 'damage' from template_settings where template = 'ShopItemKit'")).isEqualTo("77")
        assertThat(status(id)).isEqualTo("STALE")
        assertThat(status(other)).describedAs("never applied stays so").isEqualTo("NEVER_APPLIED")
    }

    @Test
    fun `a push of a field the template does not take from a parameter is TEMPLATE_FIELD_NOT_REVERSIBLE`() {
        applied(repeat(shop()))
        updateTier(1, "level: 11")
        val r = graphql.execute("mutation { pushShopTierOverrideToTemplate(input: { id: \"${tierId(11)}\", expectedVersion: ${tierVersion(11)}, field: \"level\" }) { __typename ... on ValidationFailed { violations { code } } } }")
        assertThat(r.get("pushShopTierOverrideToTemplate.violations.0.code")).isEqualTo("TEMPLATE_FIELD_NOT_REVERSIBLE")
    }

    @Test
    fun `a push without the right to update the settings is refused and changes nothing`() {
        val id = kit(1)
        applied(id)
        val a = kitItems().first()
        graphql.execute("mutation { updateShopItemWeaponMeta(shopItemId: \"$a\", expectedVersion: 0, input: { damage: 77 }) { __typename } }")
        val (_, user) = account("content")
        val v = scalar("select version from shop_item where id = ?::uuid", a)
        val r = user.execute("mutation { pushShopItemOverrideToTemplate(input: { id: \"$a\", expectedVersion: $v, field: \"weaponMeta.damage\" }) { __typename } }")
        assertThat(r.extension("classification")).describedAs(r.toString()).isEqualTo("FORBIDDEN")
        assertThat(text("select data ->> 'damage' from template_settings where template = 'ShopItemKit'")).isEqualTo("10")
    }

    // ---- template-apply: plan

    @Test
    fun `a plan writes nothing`() {
        val id = repeat(shop(), 1, 20, 1)
        val statistics = statistics()
        statistics.clear()
        val result = plan(id)
        assertThat(planItems(result)).hasSize(20)
        assertThat(statistics.entityInsertCount + statistics.entityUpdateCount + statistics.entityDeleteCount).isZero()
        assertThat(tiers()).isZero()
    }

    @Test
    fun `a plan of 10 nodes and a plan of 200 nodes take the same number of queries`() {
        val s = shop()
        val small = repeat(s, 1, 10, 1)
        val large = repeat(s, 1001, 1200, 1)
        applied(small); applied(large)
        val statistics = statistics()
        plan(small); plan(large)
        val a = statistics.prepareStatementCount.also { plan(small) }
        val b = statistics.prepareStatementCount
        plan(large)
        val c = statistics.prepareStatementCount
        assertThat(c - b).isEqualTo(b - a)
    }

    @Test
    fun `the plan of a changed template has the field changes, and the overridden one is flagged`() {
        val id = repeat(shop(), 1, 5, 4)
        applied(id)
        updateTier(1, "content: \"copper\"")
        graphql.execute("mutation { updateShopTierRepeatTemplateSettings(id: \"${text("select id::text from template_settings where template = 'ShopTierRepeat'")}\", expectedVersion: 0, input: { settings: { condition: \"vip\" } }) { __typename } }")
        val item = item(plan(id), "level:1")
        assertThat(item["action"]).isEqualTo("UPDATE")
        @Suppress("UNCHECKED_CAST")
        val changes = (item["changes"] as List<Map<String, Any?>>).associateBy { it["field"] }
        assertThat(changes.getValue("condition")).containsEntry("overridden", false).containsEntry("from", "\"none\"").containsEntry("to", "\"vip\"")
        assertThat(changes.getValue("content")).containsEntry("overridden", true)
    }

    @Test
    fun `when the only difference is an overridden field the action is SKIP`() {
        val id = repeat(shop(), 1, 5, 4)
        applied(id)
        updateTier(1, "content: \"copper\"")
        graphql.execute("mutation { updateShopTierRepeatTemplateInstance(id: \"$id\", expectedVersion: ${instanceVersion(id)}, input: { params: { shopId: \"${text("select shop_id::text from shop_tier limit 1")}\", startLevel: 1, period: 4, endLevel: 5, content: \"platinum\" } }) { __typename } }")
        val plan = plan(id)
        assertThat(item(plan, "level:1")["action"]).isEqualTo("SKIP")
        assertThat(item(plan, "level:5")["action"]).isEqualTo("UPDATE")
    }

    @Test
    fun `the plan shows the change of a field of a meta`() {
        val id = kit(1)
        applied(id)
        graphql.execute("mutation { updateShopItemKitTemplateSettings(id: \"${text("select id::text from template_settings where template = 'ShopItemKit'")}\", expectedVersion: 0, input: { settings: { weapon: \"sword\", damage: 50 } }) { __typename } }")
        val change = (planItems(plan(id)).single()["changes"] as List<*>).map { it as Map<*, *> }.single { it["field"] == "weaponMeta.damage" }
        assertThat(change["from"]).isEqualTo("10")
        assertThat(change["to"]).isEqualTo("50")
    }

    @Test
    fun `a shorter range deletes a tier without edits, and a tier with an edit is a CONFLICT DELETE_OVERRIDDEN`() {
        val s = shop()
        val id = repeat(s, 1, 9, 4)
        applied(id)
        updateTier(5, "content: \"copper\"")
        graphql.execute("mutation { updateShopTierRepeatTemplateInstance(id: \"$id\", expectedVersion: ${instanceVersion(id)}, input: { params: { shopId: \"${s.id}\", startLevel: 1, period: 4, endLevel: 1, content: \"gold\" } }) { __typename } }")
        val plan = plan(id)
        assertThat(item(plan, "level:5")).containsEntry("action", "CONFLICT").containsEntry("reason", "DELETE_OVERRIDDEN")
        assertThat(item(plan, "level:9")["action"]).isEqualTo("DELETE")
    }

    @Test
    fun `a place taken by a manual tier is a CONFLICT SLOT_UNMANAGED with the id of the tier, one of another instance is SLOT_FOREIGN`() {
        val s = shop()
        val manual = manualTier(s, 1)
        val plan = plan(repeat(s, 1, 5, 4))
        assertThat(item(plan, "level:1")).containsEntry("action", "CONFLICT").containsEntry("reason", "SLOT_UNMANAGED").containsEntry("occupantId", manual.id.toString())
        val other = expire(s, listOf(5))
        applied(other)
        assertThat(item(plan(repeat(s, 5, 5, 1)), "level:5")).containsEntry("reason", "SLOT_FOREIGN")
    }

    // fingerprint

    @Test
    fun `two plans without a change between have the same fingerprint, a change of a meta only changes it`() {
        val id = kit(1)
        applied(id)
        val first = fingerprint(id)
        assertThat(fingerprint(id)).isEqualTo(first)
        graphql.execute("mutation { updateShopItemWeaponMeta(shopItemId: \"${kitItems().first()}\", expectedVersion: 0, input: { damage: 3 }) { __typename } }")
        assertThat(fingerprint(id)).isNotEqualTo(first)
    }

    // ---- template-apply: apply

    @Test
    fun `apply with a stale fingerprint is VersionConflict and writes nothing`() {
        val id = repeat(shop())
        applied(id)
        val old = fingerprint(id)
        updateTier(1, "content: \"copper\"")
        val r = apply(id, old)
        assertThat(r.get("applyTemplate.__typename")).isEqualTo("VersionConflict")
        assertThat(status(id)).isEqualTo("UP_TO_DATE")
    }

    @Test
    fun `apply does create, update and delete, skips the conflicts and lists them`() {
        val s = shop()
        val manual = manualTier(s, 1)
        val id = repeat(s, 1, 9, 4)
        val result = applied(id)
        assertThat(result).containsEntry("created", 2).containsEntry("updated", 0).containsEntry("deleted", 0)
        assertThat(result["skipped"]).isEqualTo(listOf("level:1"))
        assertThat(tiers()).isEqualTo(3)
        assertThat(text("select content from shop_tier where id = ?::uuid", manual.id.toString())).isEqualTo("manual")
        assertThat(status(id)).isEqualTo("STALE")
    }

    @Test
    fun `an overwrite of a field takes the value of the template and drops the override`() {
        val id = repeat(shop())
        applied(id)
        updateTier(5, "content: \"copper\"")
        val result = applied(id, "{ key: \"level:5\", overwriteFields: [\"content\"] }")
        assertThat(result["updated"]).isEqualTo(1)
        assertThat(content(5)).isEqualTo("gold")
        assertThat(overrides(5)).isEmpty()
    }

    @Test
    fun `a skipped item stays as it is and the instance stays stale`() {
        val s = shop()
        val id = repeat(s, 1, 9, 4)
        applied(id)
        graphql.execute("mutation { updateShopTierRepeatTemplateInstance(id: \"$id\", expectedVersion: ${instanceVersion(id)}, input: { params: { shopId: \"${s.id}\", startLevel: 1, period: 4, endLevel: 9, content: \"platinum\" } }) { __typename } }")
        val result = applied(id, "{ key: \"level:9\", skip: true }")
        assertThat(result["skipped"]).isEqualTo(listOf("level:9"))
        assertThat(content(9)).isEqualTo("gold")
        assertThat(content(1)).isEqualTo("platinum")
        assertThat(status(id)).isEqualTo("STALE")
    }

    @Test
    fun `a conflict of a delete is resolved by UNLINK, the tier stays with its values`() {
        val s = shop()
        val id = repeat(s, 1, 9, 4)
        applied(id)
        updateTier(5, "content: \"copper\"")
        graphql.execute("mutation { updateShopTierRepeatTemplateInstance(id: \"$id\", expectedVersion: ${instanceVersion(id)}, input: { params: { shopId: \"${s.id}\", startLevel: 1, period: 4, endLevel: 1, content: \"gold\" } }) { __typename } }")
        applied(id, "{ key: \"level:5\", resolve: UNLINK }")
        assertThat(content(5)).isEqualTo("copper")
        assertThat(scalar("select count(*) from shop_tier where level = 5 and template_key is null")).isEqualTo(1)
        assertThat(scalar("select count(*) from shop_tier where level = 9")).isZero()
    }

    @Test
    fun `a takeover on an item that is not a conflict is a violation of the item and nothing changes`() {
        val id = repeat(shop())
        val r = apply(id, items = "{ key: \"level:1\", takeover: true }")
        assertThat(r.get("applyTemplate.__typename")).isEqualTo("ValidationFailed")
        assertThat(r.get("applyTemplate.violations.0.path")).isEqualTo(listOf("items", "0", "takeover"))
        assertThat(tiers()).isZero()
    }

    @Test
    fun `a takeover links a manual tier and keeps its values as overrides`() {
        val s = shop()
        val manual = manualTier(s, 1)
        val id = repeat(s, 1, 5, 4)
        applied(id, "{ key: \"level:1\", takeover: true }")
        assertThat(text("select template_key from shop_tier where id = ?::uuid", manual.id.toString())).isEqualTo("level:1")
        assertThat(overrides(1)).isEqualTo("content")
        assertThat(content(1)).isEqualTo("manual")
    }

    @Test
    fun `a takeover from another instance excludes the key there`() {
        val s = shop()
        val other = expire(s, listOf(5))
        applied(other)
        val id = repeat(s, 5, 5, 1)
        applied(id, "{ key: \"level:5\", takeover: true }")
        assertThat(text("select template_instance_id::text from shop_tier where level = 5")).isEqualTo(id)
        assertThat(text("select array_to_string(excluded_keys, ',') from template_instance where id = ?::uuid", other)).isEqualTo("level:5")
    }

    @Test
    fun `a rule of the entity broken at one item names the item and creates nothing`() {
        val s = shop()
        val id = repeat(s, 1, 9, 4)
        // The rule of ShopTier: a level has a content; the template gives an empty one for the whole instance, so the first item names itself.
        graphql.execute("mutation { updateShopTierRepeatTemplateInstance(id: \"$id\", expectedVersion: ${instanceVersion(id)}, input: { params: { shopId: \"${s.id}\", startLevel: 1, period: 4, endLevel: 9, content: \"\" } }) { __typename } }")
        val r = apply(id)
        assertThat(r.get("applyTemplate.__typename")).isEqualTo("ValidationFailed")
        assertThat(r.get("applyTemplate.violations.0.path.0")).isEqualTo("items")
        assertThat(tiers()).isZero()
    }

    @Test
    fun `an apply is one change group for the tiers and the instance`() {
        val id = repeat(shop(), 1, 9, 4)
        val revBefore = scalar("select coalesce(max(rev), 0) from history.revinfo")
        applied(id)
        assertThat(scalar("select count(distinct change_group_id) from history.revinfo where rev > ?", revBefore)).isEqualTo(1)
        assertThat(scalar("select count(*) from history.shop_tier_aud")).isEqualTo(3)
    }

    @Test
    fun `two applies with one fingerprint at the same time, one is applied and the other is a VersionConflict`() {
        val id = repeat(shop(), 1, 20, 1)
        val fingerprint = fingerprint(id)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val results = (1..2).map { pool.submit(Callable { apply(id, fingerprint).get("applyTemplate.__typename") }) }.map { it.get() }
            assertThat(results).containsExactlyInAnyOrder("TemplateApplied", "VersionConflict")
            assertThat(tiers()).isEqualTo(20)
        } finally {
            pool.shutdown()
        }
    }

    // bulk

    @Test
    fun `bulk apply writes all the instances, and one stale fingerprint fails them all`() {
        val s = shop()
        val a = repeat(s, 1, 5, 4)
        val b = repeat(s, 2, 6, 4)
        val fa = fingerprint(a); val fb = fingerprint(b)
        val bad = graphql.execute("mutation { bulkApplyTemplates(input: { items: [{ instanceId: \"$a\", fingerprint: \"$fa\" }, { instanceId: \"$b\", fingerprint: \"stale\" }] }) { __typename ... on BulkFailed { items { id error { __typename } } } } }")
        assertThat(bad.get("bulkApplyTemplates.__typename")).describedAs(bad.toString()).isEqualTo("BulkFailed")
        assertThat(tiers()).isZero()
        val ok = graphql.execute("mutation { bulkApplyTemplates(input: { items: [{ instanceId: \"$a\", fingerprint: \"$fa\" }, { instanceId: \"$b\", fingerprint: \"$fb\" }] }) { __typename ... on TemplatesApplied { items { created } } } }")
        assertThat(ok.get("bulkApplyTemplates.__typename")).isEqualTo("TemplatesApplied")
        assertThat(tiers()).isEqualTo(4)
    }

    // scheduled

    private fun schedule(document: String): String {
        val r = graphql.execute(
            "mutation(\$at: Instant!, \$doc: String!) { scheduleOperation(input: { runAt: \$at, document: \$doc }) { __typename ... on ScheduledOperation { id } ... on ValidationFailed { violations { path code } } } }",
            mapOf("at" to Instant.now().plus(Duration.ofSeconds(1)).toString(), "doc" to document),
        )
        check(r.get("scheduleOperation.__typename") == "ScheduledOperation") { r.toString() }
        return r.get("scheduleOperation.id") as String
    }

    private fun finished(id: String): Pair<String, String?> {
        val deadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < deadline) {
            val row = jdbc.queryForMap("select status, error_code from scheduled_operation where id = ?::uuid", id)
            if (row["status"] !in setOf("PENDING", "RUNNING")) return row["status"] as String to row["error_code"] as String?
            Thread.sleep(200)
        }
        error("The operation did not finish")
    }

    @Test
    fun `a scheduled apply runs as the author when the data did not change, and fails with VERSION_CONFLICT when it did`() {
        val s = shop()
        val ok = repeat(s, 1, 5, 4)
        val okRun = schedule(applyDocument(ok, fingerprint(ok)))
        assertThat(finished(okRun).first).isEqualTo("SUCCEEDED")
        assertThat(status(ok)).isEqualTo("UP_TO_DATE")
        val changed = repeat(s, 21, 25, 4)
        val staleRun = schedule(applyDocument(changed, fingerprint(changed)))
        graphql.execute("mutation { updateShopTierRepeatTemplateInstance(id: \"$changed\", expectedVersion: ${instanceVersion(changed)}, input: { params: { shopId: \"${s.id}\", startLevel: 21, period: 4, endLevel: 25, content: \"other\" } }) { __typename } }")
        val (status, code) = finished(staleRun)
        assertThat(status).isEqualTo("FAILED")
        assertThat(code).isEqualTo("VERSION_CONFLICT")
        assertThat(scalar("select count(*) from shop_tier where level in (21, 25)")).isZero()
    }

    @Test
    fun `rolling back a group that changed the template instance is refused and changes nothing`() {
        val id = repeat(shop(), 1, 5, 4)
        fun refused() {
            val group = text("select change_group_id::text from history.revinfo order by rev desc limit 1")
            val result = graphql.execute("mutation { rollbackChangeGroup(input: { changeGroupId: \"$group\" }) { __typename ... on BulkFailed { items { id } } } }")
            assertThat(result.expectMember("BulkFailed", "rollbackChangeGroup")["items"]).isEqualTo(listOf(mapOf("id" to id)))
        }
        applied(id)
        refused()
        assertThat(tiers()).isEqualTo(2)
        graphql.execute("mutation { deleteShopTier(input: { id: \"${tierId(5)}\" }) { __typename } }").expectMember("Deleted", "deleteShopTier")
        refused()
        assertThat(tiers()).isEqualTo(1)
    }

    // metrics

    @Test
    fun `the apply has a timer tagged with the template and the outcome`() {
        val id = repeat(shop())
        applied(id)
        val timer = meters.find("sp.template.apply").tag("template", "ShopTierRepeat").tag("outcome", "success").timer()
        assertThat(timer).isNotNull
        assertThat(timer!!.count()).isGreaterThanOrEqualTo(1)
        apply(id, "stale")
        assertThat(meters.find("sp.template.apply").tag("template", "ShopTierRepeat").tag("outcome", "rejected").timer()).isNotNull
    }
}

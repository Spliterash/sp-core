package ru.spliterash.core.gradle.analysis

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ApiSchemaBuilderTest {
    private fun type(kind: String, name: String, nullable: Boolean = false) = TypeR(kind, name, false, nullable)

    private fun entity(name: String, className: String, mutations: List<String>, searchable: List<String> = emptyList()) = EntityM(
        name, className, name.lowercase() + "s", name.lowercase(), mutations, false, searchable, false,
        listOf(
            FieldM("id", type("ID", "ID"), false, true, null, null, false, null, false),
            FieldM("title", type("STRING", "String"), true, true, null, null, false, null, false),
        ),
        emptyList(),
    )

    private fun model(vararg entities: EntityM) = ApiModel(entities.toList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())

    @Test
    fun `only the enabled mutations, the filter, the order and the connection are generated`() {
        val sdl = ApiSchemaBuilder.build(model(entity("Product", "x.Product", listOf("CREATE", "DELETE"))))
        assertTrue("createProduct(input: CreateProductInput!): Product!" in sdl, sdl)
        assertTrue("deleteProduct(input: DeleteProductInput!): Deleted!" in sdl, sdl)
        assertTrue("input DeleteProductInput {\n  expectedVersion: Int\n  id: ID!\n}" in sdl, sdl)
        assertFalse("updateProduct" in sdl)
        assertFalse("bulkUpdateProduct" in sdl)
        for (part in listOf("input ProductFilter", "input ProductOrder @oneOf", "type ProductConnection", "products(")) assertTrue(part in sdl, part)
    }

    @Test
    fun `the global search appears only when something is searchable`() {
        assertFalse("search(" in ApiSchemaBuilder.build(model(entity("Product", "x.Product", listOf("CREATE")))))
        val sdl = ApiSchemaBuilder.build(model(entity("Product", "x.Product", listOf("CREATE"), listOf("title"))))
        assertTrue("search(query: String!, types: [SearchableType!], first: Int = 20): [SearchHit!]!" in sdl, sdl)
        assertTrue("enum SearchableType" in sdl)
    }

    private fun json(name: String, vararg fields: Pair<String, TypeR>) =
        JsonM(name, "x.$name", false, null, fields.map { (n, t) -> FieldM(n, t, true, true, null, null, false, null, false) }, emptyList())

    private fun action(name: String, entity: String?, vararg params: Pair<String, TypeR>) = ActionM(name, "x.Actions", name, entity, params.toList(), null)

    private fun withActions(json: List<JsonM>, actions: List<ActionM>, vararg entities: EntityM) =
        ApiModel(entities.toList(), emptyList(), json, emptyList(), actions, emptyList(), emptyList(), emptyList())

    private val product = entity("Product", "x.Product", listOf("CREATE", "UPDATE"))

    @Test
    fun `a global action without parameters has no arguments and the others take one input`() {
        val sdl = ApiSchemaBuilder.build(withActions(emptyList(), listOf(action("reset", null), action("charge", null, "amount" to type("INT", "Int"))), product))
        assertTrue("  reset: BooleanValue!" in sdl, sdl)
        assertTrue("charge(input: ChargeInput!): BooleanValue!" in sdl && "input ChargeInput {\n  amount: Int!\n}" in sdl, sdl)
    }

    @Test
    fun `the only parameter input of a global action is the argument itself and an input-only class keeps one name`() {
        val sdl = ApiSchemaBuilder.build(withActions(listOf(json("BuyInput", "sku" to type("STRING", "String"))), listOf(action("buy", null, "input" to type("OBJECT", "BuyInput"))), product))
        assertTrue("buy(input: BuyInput!): BooleanValue!" in sdl, sdl)
        assertTrue("input BuyInput {\n  sku: String!\n}" in sdl, sdl)
        assertFalse("InputInput" in sdl || "type BuyInput" in sdl, sdl)
    }

    @Test
    fun `an entity action puts its id next to its parameters and flattens the object input`() {
        val settings = json("Settings", "title" to type("STRING", "String"))
        val sdl = ApiSchemaBuilder.build(withActions(listOf(settings), listOf(
            action("rename", "Product", "name" to type("STRING", "String")),
            action("configure", "Product", "input" to type("OBJECT", "Settings")),
        ), product))
        assertTrue("renameProduct(input: RenameProductInput!)" in sdl && "input RenameProductInput {\n  expectedVersion: Int\n  id: ID!\n  name: String!\n}" in sdl, sdl)
        assertTrue("input ConfigureProductInput {\n  expectedVersion: Int\n  id: ID!\n  title: String!\n}" in sdl, sdl)
        assertFalse("input SettingsInput" in sdl, "the flattened object has no input of its own: $sdl")
    }

    @Test
    fun `delete, bulk and meta mutations take one input`() {
        val holder = entity("Shop", "x.Shop", listOf("CREATE"))
        val meta = EntityM(
            "ShopTag", "x.ShopTag", "shopTags", "shop_tag", emptyList(), false, emptyList(), false,
            listOf(FieldM("label", type("STRING", "String"), true, true, null, null, false, null, false)), emptyList(), false, MetaM("Shop", "tag", true, false),
        )
        val bulk = EntityM(
            "Box", "x.Box", "boxes", "box", listOf("UPDATE"), true, emptyList(), false,
            listOf(FieldM("title", type("STRING", "String"), true, true, null, null, false, null, false)), emptyList(),
        )
        val sdl = ApiSchemaBuilder.build(model(holder, meta, bulk))
        for (part in listOf(
            "attachShopTag(input: AttachShopTagInput!)", "input AttachShopTagInput {\n  shopId: ID! @ref(type: \"Shop\")\n  label: String!\n}",
            "detachShopTag(input: DetachShopTagInput!)", "input DetachShopTagInput {\n  expectedVersion: Int\n  shopId: ID! @ref(type: \"Shop\")\n}",
            "updateShopTag(shopId: ID!, expectedVersion: Int, input: UpdateShopTagInput!)",
            "bulkUpdateBox(input: BulkUpdateBoxInput!)", "input BulkUpdateBoxInput {\n  items: [BulkItemInput!]!\n  patch: UpdateBoxInput!\n}",
            "input BulkItemInput {\n  id: ID!\n  expectedVersion: Int\n}",
            "cancelScheduledOperation(input: CancelScheduledOperationInput!)", "scheduleOperation(input: ScheduleOperationInput!)",
        )) assertTrue(part in sdl, part)
        assertFalse("input CreateShopTagInput" in sdl)
    }

    @Test
    fun `write-only restricted field stays non-null on output and carries @restricted on input only`() {
        val account = EntityM(
            "Account", "x.Account", "accounts", "account", listOf("UPDATE"), false, emptyList(), false,
            listOf(
                FieldM("id", type("ID", "ID"), false, true, null, null, false, null, false),
                FieldM("mail", type("STRING", "String"), false, false, null, null, false, null, restrictedRead = true, restrictedWrite = false),
                FieldM("prime", type("BOOLEAN", "Boolean"), true, false, null, null, false, null, restrictedRead = false, restrictedWrite = true),
            ),
            emptyList(),
        )
        val sdl = ApiSchemaBuilder.build(model(account))
        assertTrue("  mail: String @restricted\n" in sdl, sdl)
        assertTrue("  prime: Boolean! @input(required: false)\n" in sdl, sdl)
        assertTrue("input UpdateAccountInput {\n  prime: Boolean @restricted\n}" in sdl, sdl)
    }

    @Test
    fun `virtual @ApiExtra fields appear on create, update and delete inputs`() {
        val extraNote = json("ExtraNote", "text" to type("STRING", "String"))
        val entity = EntityM(
            "Order", "x.Order", "orders", "orders", listOf("CREATE", "UPDATE", "DELETE"), false, emptyList(), false,
            listOf(
                FieldM("id", type("ID", "ID"), false, true, null, null, false, null, false),
                FieldM("title", type("STRING", "String"), true, true, null, null, false, null, false),
            ),
            emptyList(),
            extras = listOf(
                ExtraM(
                    "UPDATE", "x.OrderUpdateExtra",
                    listOf(
                        ExtraFieldM("forceSync", type("BOOLEAN", "Boolean"), required = false, refTarget = null, restrictedWrite = true),
                        ExtraFieldM("note", type("OBJECT", "ExtraNote", nullable = true), required = false, refTarget = null, restrictedWrite = false),
                    ),
                ),
                ExtraM(
                    "DELETE", "x.OrderDeleteExtra",
                    listOf(ExtraFieldM("reason", type("STRING", "String"), required = true, refTarget = null, restrictedWrite = false)),
                ),
            ),
        )
        val sdl = ApiSchemaBuilder.build(withActions(listOf(extraNote), emptyList(), entity))
        assertTrue("input UpdateOrderInput {\n  forceSync: Boolean @restricted\n  note: ExtraNoteInput\n  title: String\n}" in sdl, sdl)
        assertTrue("input DeleteOrderInput {\n  expectedVersion: Int\n  id: ID!\n  reason: String!\n}" in sdl, sdl)
        assertTrue("input ExtraNoteInput {\n  text: String!\n}" in sdl, sdl)
        assertFalse("type ExtraNote" in sdl, sdl)
    }

    @Test
    fun `an empty model generates nothing`() {
        assertEquals("", ApiSchemaBuilder.build(ApiModel.EMPTY))
    }

    @Test
    fun `two classes with one GraphQL name fail the build and name both`() {
        val e = assertThrows<SpCoreAnalysisException> {
            ApiSchemaBuilder.build(model(entity("Product", "shop.Product", listOf("CREATE")), entity("Product", "legacy.Product", listOf("CREATE"))))
        }
        assertTrue("shop.Product" in e.message!! && "legacy.Product" in e.message!!, e.message)
    }

    @Test
    fun `restore brings its input and the rollback of a change group`() {
        assertFalse("rollbackChangeGroup" in ApiSchemaBuilder.build(model(product)))
        val sdl = ApiSchemaBuilder.build(model(entity("Tag", "x.Tag", listOf("UPDATE", "RESTORE"))))
        assertTrue("restoreTag(input: RestoreTagInput!)" in sdl && "rollbackChangeGroup(input: RollbackChangeGroupInput!): ChangeGroupRollback!" in sdl, sdl)
        assertTrue(Regex("input RestoreTagInput \\{\\s+expectedVersion: Int\\s+id: ID!\\s+revision: Long!").containsMatchIn(sdl), sdl)
    }

    @Test
    fun `two entities of the caller fail the build and name both`() {
        fun principal(name: String) = EntityM(name, "x.$name", name.lowercase() + "s", name.lowercase(), emptyList(), false, emptyList(), false, emptyList(), emptyList(), principal = true)
        val e = assertThrows<SpCoreAnalysisException> { ApiSchemaBuilder.build(model(principal("User"), principal("Account"))) }
        assertTrue("x.User" in e.message!! && "x.Account" in e.message!!, e.message)
    }
}

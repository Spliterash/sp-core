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
        assertTrue("deleteProduct(id: ID!, expectedVersion: Int!): Deleted!" in sdl, sdl)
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
}

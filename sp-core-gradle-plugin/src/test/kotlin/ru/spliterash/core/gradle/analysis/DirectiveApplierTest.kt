package ru.spliterash.core.gradle.analysis

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class DirectiveApplierTest {
    private val fragment = fragment("a.graphqls", """
        directive @audit(level: Int!) on OBJECT | FIELD_DEFINITION | ARGUMENT_DEFINITION | INPUT_FIELD_DEFINITION | ENUM_VALUE | UNION | INPUT_OBJECT | ENUM
        type Query { orders(first: Int): [Order!]! }
        type Order { id: ID! total: Int }
        input OrderFilter { total: Int }
        enum State { OPEN CLOSED }
    """)

    private fun assemble(vararg applications: Pair<String, String>) =
        SchemaAssembler.assemble(listOf(fragment), emptyList(), emptyMap(), emptyList(), applications.toList())

    @Test
    fun `a directive lands on a type, a field, an argument, an input field and an enum value`() {
        val schema = assemble(
            "Order" to "@audit(level: 1)", "Order.id" to "@audit(level: 2)", "Query.orders(first)" to "@audit(level: 3)",
            "OrderFilter.total" to "@audit(level: 4)", "State.OPEN" to "@audit(level: 5)",
        )
        assertTrue("type Order @audit(level : 1)" in schema, schema)
        for (n in 2..5) assertTrue("@audit(level : $n)" in schema, schema)
    }

    @Test
    fun `a missing target is an error that names it`() {
        val e = assertThrows<SpCoreAnalysisException> { assemble("Order.ghost" to "@audit(level: 1)") }
        assertTrue("Order.ghost" in e.message!!, e.message)
    }

    @Test
    fun `a directive without a definition fails the schema`() {
        val e = assertThrows<SpCoreAnalysisException> { assemble("Order" to "@unknown") }
        assertTrue("unknown" in e.message!!, e.message)
    }

    @Test
    fun `a broken directive text is an error`() {
        val e = assertThrows<SpCoreAnalysisException> { assemble("Order" to "@audit(level") }
        assertTrue("cannot be parsed" in e.message!!, e.message)
    }

    @Test
    fun `the same input gives the same schema`() {
        assertEquals(assemble("Order" to "@audit(level: 1)", "Order.id" to "@audit(level: 2)"), assemble("Order" to "@audit(level: 1)", "Order.id" to "@audit(level: 2)"))
    }

    @Test
    fun `a member directive keeps an extension of the type an extension`() {
        val extended = fragment("b.graphqls", """
            directive @audit(level: Int!) on OBJECT | FIELD_DEFINITION
            type Query { orders: [Order!]! }
            type Order { id: ID! }
            extend type Order { total: Int }
        """)
        val schema = SchemaAssembler.assemble(listOf(extended), emptyList(), emptyMap(), emptyList(), listOf("Order.id" to "@audit(level: 1)"))
        assertTrue(schema.contains("id: ID! @audit(level : 1)") && schema.contains("total: Int"), schema)
    }
}

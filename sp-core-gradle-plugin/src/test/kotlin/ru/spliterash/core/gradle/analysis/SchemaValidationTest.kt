package ru.spliterash.core.gradle.analysis

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class SchemaValidationTest {
    @Test
    fun `a reference to an unknown type fails with the type name`() {
        val fragment = fragment("a.graphqls", "type Query { _empty: Boolean }\ntype Order { owner: Missing }")
        val e = assertThrows<SpCoreAnalysisException> { SchemaAssembler.assemble(listOf(fragment), emptyList(), emptyMap()) }
        assertTrue("Missing" in e.message!!, e.message)
    }

    @Test
    fun `an invalid union member fails`() {
        val fragment = fragment("a.graphqls", "type Query { _empty: Boolean }\nunion U = Boolean")
        val e = assertThrows<SpCoreAnalysisException> { SchemaAssembler.assemble(listOf(fragment), emptyList(), emptyMap()) }
        assertTrue("U" in e.message!!, e.message)
    }

    @Test
    fun `a type that does not implement its interface fails`() {
        val fragment = fragment("a.graphqls", "type Query { _empty: Boolean }\ninterface Node { id: ID! }\ntype Order implements Node { name: String }")
        val e = assertThrows<SpCoreAnalysisException> { SchemaAssembler.assemble(listOf(fragment), emptyList(), emptyMap()) }
        assertTrue("Node" in e.message!! || "Order" in e.message!!, e.message)
    }
}

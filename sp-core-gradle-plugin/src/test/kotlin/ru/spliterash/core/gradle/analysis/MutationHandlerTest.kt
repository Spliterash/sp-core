package ru.spliterash.core.gradle.analysis

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class MutationHandlerTest {
    private val schema = fragment("a.graphqls", """
        type Query { _empty: Boolean }
        type Order { id: ID! }
        type Mutation { buy: Order
          refund: Order }
    """)

    @Test
    fun `a field without a handler fails`() {
        val e = assertThrows<SpCoreAnalysisException> { SchemaAssembler.assemble(listOf(schema), listOf(mutation("buy")), emptyMap()) }
        assertTrue("Mutation.refund has no handler" in e.message!!, e.message)
    }

    @Test
    fun `a handler without a field fails and names the method`() {
        val e = assertThrows<SpCoreAnalysisException> {
            SchemaAssembler.assemble(listOf(schema), listOf(mutation("buy"), mutation("refund"), mutation("ghost", owner = "app/Ghost")), emptyMap())
        }
        assertTrue("app/Ghost.ghost" in e.message!! && "Mutation.ghost" in e.message!!, e.message)
    }

    @Test
    fun `two handlers for one field fail`() {
        val e = assertThrows<SpCoreAnalysisException> {
            SchemaAssembler.assemble(
                listOf(schema), listOf(mutation("buy", owner = "app/A"), mutation("buy", owner = "app/B"), mutation("refund")), emptyMap(),
            )
        }
        assertTrue("Mutation.buy has several handlers" in e.message!! && "app/A.buy" in e.message!! && "app/B.buy" in e.message!!, e.message)
    }
}

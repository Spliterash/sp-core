package ru.spliterash.core.gradle.analysis

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class FragmentMergeTest {
    private val query = fragment("query.graphqls", "type Query { _empty: Boolean }")

    @Test
    fun `extensions of Query and Mutation from several fragments are merged`() {
        val sdl = SchemaAssembler.assemble(
            listOf(
                query,
                fragment("a.graphqls", "extend type Query { a: Boolean }\nextend type Mutation { buy: Order }\ntype Order { id: ID! }"),
                fragment("b.graphqls", "extend type Query { b: Boolean }\ntype Mutation { sell: Order }"),
            ),
            listOf(mutation("buy"), mutation("sell")), emptyMap(),
        )
        assertTrue("a: Boolean" in sdl && "b: Boolean" in sdl && "_empty: Boolean" in sdl, sdl)
        assertTrue("buy: BuyResult" in sdl && "sell: SellResult" in sdl, sdl)
    }

    @Test
    fun `a type declared in two fragments fails and names both`() {
        val e = assertThrows<SpCoreAnalysisException> {
            SchemaAssembler.assemble(
                listOf(query, fragment("a.graphqls", "type Order { id: ID! }", ":x"), fragment("b.graphqls", "type Order { name: String }", ":y")),
                emptyList(), emptyMap(),
            )
        }
        val m = e.message!!
        assertTrue("'Order'" in m && "graphql/a.graphqls (:x)" in m && "graphql/b.graphqls (:y)" in m, m)
    }

    @Test
    fun `a syntax error names the fragment`() {
        val e = assertThrows<SpCoreAnalysisException> {
            SchemaAssembler.assemble(listOf(query, fragment("broken.graphqls", "type Order {")), emptyList(), emptyMap())
        }
        assertTrue("graphql/broken.graphqls" in e.message!!, e.message)
    }

    @Test
    fun `a field declared twice in Mutation fails`() {
        val e = assertThrows<SpCoreAnalysisException> {
            SchemaAssembler.assemble(
                listOf(query, fragment("a.graphqls", "type Order { id: ID! }\ntype Mutation { buy: Order }\nextend type Mutation { buy: Order }")),
                listOf(mutation("buy")), emptyMap(),
            )
        }
        assertTrue("Mutation.buy is declared more than once" in e.message!!, e.message)
    }
}

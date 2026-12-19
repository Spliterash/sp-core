package ru.spliterash.core.gradle.analysis

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DeterministicPrintTest {
    private val fragments = listOf(
        fragment("a.graphqls", "type Query { z: Boolean, a: Order }\ntype Order { id: ID!, name: String }\nextend type Mutation { buy: Order }", ":a"),
        fragment("b.graphqls", "type Mutation { sell: Order }\nenum Kind { B, A }\ninput In { y: Int, x: Int }", ":b"),
        fragment("c.graphqls", "extend type Query { m: Kind }\nscalar Instant", ":c"),
    )
    private val ops = listOf(
        mutation("buy", setOf("app/NoMoneyException", "app/NotFoundException")),
        mutation("sell", setOf("app/NotFoundException")),
    )
    private val errors = errorInfos("app/NoMoneyException", "app/NotFoundException")

    @Test
    fun `any order of fragments and operations gives the same bytes`() {
        val reference = SchemaAssembler.assemble(fragments, ops, errors)
        val permutations = listOf(fragments.reversed(), listOf(fragments[1], fragments[2], fragments[0]), listOf(fragments[2], fragments[0], fragments[1]))
        for (p in permutations) assertEquals(reference, SchemaAssembler.assemble(p, ops.reversed(), errors))
    }

    @Test
    fun `output is sorted by name`() {
        val names = Regex("^(?:type|interface|union|enum|input|scalar) (\\w+)", RegexOption.MULTILINE)
            .findAll(SchemaAssembler.assemble(fragments, ops, errors)).map { it.groupValues[1] }.toList()
        assertEquals(names.sorted(), names)
    }
}

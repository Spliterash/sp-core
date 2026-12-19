package ru.spliterash.core.gradle.analysis

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class UnionRewriteTest {
    private val base = fragment("a.graphqls", """
        type Query { _empty: Boolean }
        input BuyInput { sku: String! }
        type Order { id: ID! }
        type Pong { ok: Boolean }
        type Mutation {
          buy(input: BuyInput!): Order!
          ping: Pong
        }
    """)

    private val errors = errorInfos("app/NoMoneyException", "app/NotFoundException")

    @Test
    fun `buy gets a flat union with the result first and errors by name`() {
        val sdl = SchemaAssembler.assemble(
            listOf(base),
            listOf(mutation("buy", setOf("app/NotFoundException", "app/NoMoneyException")), mutation("ping")), errors,
        )
        val expected = """
            interface ApiError {
              code: String!
              message: String!
            }

            input BuyInput {
              sku: String!
            }

            union BuyResult = Order | NoMoney | NotFound

            interface CommonError implements ApiError {
              code: String!
              message: String!
            }

            interface DomainError implements ApiError {
              code: String!
              message: String!
            }

            type Mutation {
              buy(input: BuyInput!): BuyResult!
              ping: PingResult
            }

            type NoMoney implements ApiError & DomainError {
              code: String!
              message: String!
            }

            type NotFound implements ApiError & CommonError {
              code: String!
              message: String!
            }

            type Order {
              id: ID!
            }

            union PingResult = Pong

            type Pong {
              ok: Boolean
            }

            type Query {
              _empty: Boolean
            }

        """.trimIndent()
        assertEquals(expected, sdl)
    }

    @Test
    fun `a mutation without errors still gets a union`() {
        val sdl = SchemaAssembler.assemble(listOf(base), listOf(mutation("buy"), mutation("ping")), emptyMap())
        assertTrue("union PingResult = Pong\n" in sdl && "union BuyResult = Order\n" in sdl, sdl)
    }

    @Test
    fun `a scalar result is rejected with the field name`() {
        val fragment = fragment("a.graphqls", "type Query { _empty: Boolean }\ntype Mutation { deleteFoo(id: ID!): Boolean }")
        val e = assertThrows<SpCoreAnalysisException> { SchemaAssembler.assemble(listOf(fragment), listOf(mutation("deleteFoo")), emptyMap()) }
        assertTrue("'deleteFoo' must be an object type" in e.message!!, e.message)
    }

    @Test
    fun `a list result is rejected`() {
        val fragment = fragment("a.graphqls", "type Query { _empty: Boolean }\ntype Order { id: ID! }\ntype Mutation { buyMany: [Order!]! }")
        val e = assertThrows<SpCoreAnalysisException> { SchemaAssembler.assemble(listOf(fragment), listOf(mutation("buyMany")), emptyMap()) }
        assertTrue("'buyMany' must be an object type" in e.message!!, e.message)
    }

    @Test
    fun `an existing type with the name of the union is a conflict`() {
        val fragment = fragment("a.graphqls", "type Query { _empty: Boolean }\ntype Order { id: ID! }\ntype BuyResult { x: Int }\ntype Mutation { buy: Order }")
        val e = assertThrows<SpCoreAnalysisException> { SchemaAssembler.assemble(listOf(fragment), listOf(mutation("buy")), emptyMap()) }
        assertTrue("BuyResult" in e.message!!, e.message)
    }

    @Test
    fun `an error type clashing with a declared type is a conflict`() {
        val fragment = fragment("a.graphqls", "type Query { _empty: Boolean }\ntype Order { id: ID! }\ntype NoMoney { x: Int }\ntype Mutation { buy: Order }")
        val e = assertThrows<SpCoreAnalysisException> {
            SchemaAssembler.assemble(listOf(fragment), listOf(mutation("buy", setOf("app/NoMoneyException"))), errors)
        }
        assertTrue("'NoMoney'" in e.message!! && "app.NoMoneyException" in e.message!!, e.message)
    }

    @Test
    fun `without any mutation only the error interfaces are added`() {
        val sdl = SchemaAssembler.assemble(listOf(fragment("a.graphqls", "type Query { _empty: Boolean }")), emptyList(), emptyMap())
        assertTrue("interface ApiError" in sdl && "interface CommonError implements ApiError" in sdl && "interface DomainError implements ApiError" in sdl, sdl)
        assertTrue("Mutation" !in sdl, sdl)
    }
}

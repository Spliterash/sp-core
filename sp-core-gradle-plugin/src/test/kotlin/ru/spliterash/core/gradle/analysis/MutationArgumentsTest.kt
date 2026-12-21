package ru.spliterash.core.gradle.analysis

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** A mutation takes no arguments or one `input`; only `update*` may add an id and expectedVersion. */
class MutationArgumentsTest {
    private fun assemble(mutations: String, vararg handlers: String): String = SchemaAssembler.assemble(
        listOf(fragment("a.graphqls", """
            type Query { _empty: Boolean }
            input FooInput { a: String }
            input BarInput { a: String }
            type Foo { id: ID! }
            type Mutation {
            $mutations
            }
        """)),
        handlers.map { mutation(it) }, emptyMap(),
    )

    private fun rejected(mutations: String, vararg handlers: String): String =
        assertThrows<SpCoreAnalysisException> { assemble(mutations, *handlers) }.message!!

    @Test
    fun `no arguments, a single input and an update with id and version are valid`() {
        val sdl = assemble(
            """
              ping: Foo!
              foo(input: FooInput!): Foo!
              updateFoo(id: ID!, expectedVersion: Int!, input: FooInput!): Foo!
              updateBar(fooId: ID!, expectedVersion: Int!, input: BarInput!): Foo!
              updateBaz(id: ID!, input: BarInput!): Foo!
            """.trimIndent(),
            "ping", "foo", "updateFoo", "updateBar", "updateBaz",
        )
        assertTrue("updateFoo(expectedVersion: Int!, id: ID!, input: FooInput!)" in sdl, sdl)
    }

    @Test
    fun `several plain arguments are refused`() {
        val message = rejected("foo(a: String!, b: Int!): Foo!", "foo")
        assertTrue("Mutation.foo(a, b)" in message && "single 'input" in message, message)
    }

    @Test
    fun `a delete with id and version is refused, only update may have them`() {
        assertTrue("Mutation.deleteBar(id, expectedVersion)" in rejected("deleteBar(id: ID!, expectedVersion: Int!): Foo!", "deleteBar"))
    }

    @Test
    fun `an id next to an input is refused outside update`() {
        assertTrue("Mutation.bar(id, input)" in rejected("bar(id: ID!, input: BarInput!): Foo!", "bar"))
    }

    @Test
    fun `a single argument must be a non-null input object named input`() {
        assertTrue("Mutation.one(a)" in rejected("one(a: FooInput!): Foo!", "one"))
        assertTrue("Mutation.two(input)" in rejected("two(input: FooInput): Foo!", "two"))
        assertTrue("Mutation.three(input)" in rejected("three(input: String!): Foo!", "three"))
    }

    @Test
    fun `an update takes no other argument and exactly one id`() {
        assertTrue("Mutation.updateFoo(" in rejected("updateFoo(id: ID!, note: String, input: FooInput!): Foo!", "updateFoo"))
        assertTrue("Mutation.updateFoo(" in rejected("updateFoo(expectedVersion: Int!, input: FooInput!): Foo!", "updateFoo"))
        assertTrue("Mutation.updateFoo(" in rejected("updateFoo(id: ID!, barId: ID!, input: FooInput!): Foo!", "updateFoo"))
    }
}

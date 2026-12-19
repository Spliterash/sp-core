package ru.spliterash.core.templates

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** The graph of a template: stable keys, the order of references and the errors of building. */
class GraphTest {
    class Level(var level: Int = 0, var content: String = "", var card: Card? = null)
    class Card(var title: String = "")
    class Variation(var name: String = "")
    class Params(val from: Int, val to: Int, val content: String)
    class Settings(val bonus: String)

    private val p = Params(5, 15, "gold")
    private val s = Settings("x")

    private fun build(allowed: Set<kotlin.reflect.KClass<*>> = setOf(Level::class, Card::class), block: GraphBuilder.() -> Unit) =
        GraphBuilder(p, s).apply(block).build("Repeat", allowed)

    @Test
    fun `keys come only from the parameters and do not depend on the order of declaration`() {
        val graph = build {
            for (level in p.from..p.to step 5) node<Level>("track:FREE:level:$level") { set(Level::level, level); bind(Level::content, Params::content) }
        }
        assertEquals(listOf("track:FREE:level:5", "track:FREE:level:10", "track:FREE:level:15"), graph.nodes.map { it.key })
        val node = graph["track:FREE:level:10"]!!
        assertEquals(mapOf("content" to "params.content"), node.bindings)
        assertEquals(setOf("level", "content"), node.managed)
        assertEquals(NodeValue.Literal("gold"), node.values["content"])
    }

    @Test
    fun `a duplicate key names the template and the key`() {
        val e = assertThrows<TemplateGraphException> { build { node<Level>("a") {}; node<Level>("a") {} } }
        assertEquals("Template Repeat: duplicate key a", e.message)
    }

    @Test
    fun `a type outside generates is an error`() {
        val e = assertThrows<TemplateGraphException> { build { node<Variation>("v") {} } }
        assertTrue("Variation" in e.message!! && "does not generate" in e.message!!, e.message)
    }

    @Test
    fun `a cycle of references is an error and a reference to a missing node too`() {
        val cycle = assertThrows<TemplateGraphException> {
            build { node<Card>("x") {}; node<Level>("a") { set(Level::card, ref<Card>("a")) } }
        }
        assertTrue("cycle" in cycle.message!! && "a" in cycle.message!!, cycle.message)
        val missing = assertThrows<TemplateGraphException> { build { node<Level>("a") { set(Level::card, ref<Card>("zzz")) } } }
        assertTrue("zzz" in missing.message!!, missing.message)
    }

    @Test
    fun `a node comes after the nodes it refers to`() {
        val graph = build { node<Level>("card-holder") { set(Level::card, ref<Card>("card")) }; node<Card>("card") { set(Card::title, "t") } }
        assertEquals(listOf("card", "card-holder"), graph.nodes.map { it.key })
    }

    @Test
    fun `bind needs a property of the parameters or of the settings`() {
        assertThrows<IllegalArgumentException> { build { node<Level>("a") { bind(Level::content, Card::title) } } }
    }
}

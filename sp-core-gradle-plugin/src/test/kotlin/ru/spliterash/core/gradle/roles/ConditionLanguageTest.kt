package ru.spliterash.core.gradle.roles

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ConditionLanguageTest {
    private fun shape(s: Syn): String = when (s) {
        is SOr -> "or(" + s.items.joinToString(",", transform = ::shape) + ")"
        is SAnd -> "and(" + s.items.joinToString(",", transform = ::shape) + ")"
        is SNot -> "not(" + shape(s.item) + ")"
        is SCmp -> "${s.op}"
        is SIn -> "in"
        is SIsNull -> if (s.negated) "notnull" else "null"
        is SPredicate -> "pred(" + s.path.segments.joinToString(".") { it.name } + ")"
    }

    private fun parse(text: String) = shape(ConditionParser.parse(text))

    @Test
    fun `not binds tighter than and, and tighter than or`() {
        assertEquals("or(and(==,not(==)),==)", parse("a == 1 and not b == 2 or c == 3"))
        assertEquals("not(or(==,==))", parse("not (a == 1 or b == 2)"))
    }

    @Test
    fun `parentheses change the grouping`() {
        assertEquals("and(or(==,==),==)", parse("(a == 1 or b == 2) and c == 3"))
        assertEquals("or(==,==)", parse("((a == 1) or (b == 2))"))
    }

    @Test
    fun `in, is null, is not null, literals and variables are parsed`() {
        assertEquals("in", parse("state in ['A', 'B']"))
        assertEquals("null", parse("a.b is null"))
        assertEquals("notnull", parse("a.b is not null"))
        assertEquals(">=", parse("born >= \$now"))
        assertEquals("==", parse("owner.id == \$currentAccountId"))
        val cmp = ConditionParser.parse("name == 'it''s' and n == -3 and r == 1.5 and ok == true") as SAnd
        assertEquals("it's", ((cmp.items[0] as SCmp).right as SLit).value)
        assertEquals(-3L, ((cmp.items[1] as SCmp).right as SLit).value)
        assertEquals(1.5, ((cmp.items[2] as SCmp).right as SLit).value)
        assertEquals(true, ((cmp.items[3] as SCmp).right as SLit).value)
    }

    @Test
    fun `a syntax error carries the column`() {
        fun at(text: String) = assertThrows<ConditionError> { ConditionParser.parse(text) }.offset
        assertEquals(7, at("a == 1 )"))
        assertEquals(2, at("a = 1"))
        assertEquals(5, at("a == 'x"))
        assertEquals(4, at("a =="))
        assertEquals(5, at("a is nul"))
        assertEquals(11, at("a in ['x', b]"))
    }

    @Test
    fun `named predicates parse standalone, negated and chained`() {
        assertEquals("pred(active)", parse("active"))
        assertEquals("and(not(pred(archived)),pred(lootbox.active))", parse("not archived and lootbox.active"))
    }

    @Test
    fun `a keyword is not a field name`() {
        assertTrue(assertThrows<ConditionError> { ConditionParser.parse("and == 1") }.message!!.contains("keyword"))
    }
}

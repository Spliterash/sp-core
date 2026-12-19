@file:OptIn(org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi::class)

package ru.spliterash.core.ksp

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import java.io.File

class KDocIndependenceTest {
    private val plain = "package x\n" + MODEL

    private val documented = "package x\n// line comment\n/** An order. Mentions @Action and \"quotes\". */\n" + MODEL.replace("class Account", "/** Doc */ class Account")

    @Test
    fun `KDoc and comments do not change any generated file`() {
        val a = runKsp(plain).resources
        val b = runKsp(documented).resources
        assertEquals(a.keys, b.keys)
        for (name in a.keys) assertArrayEquals(a.getValue(name), b.getValue(name), name)
    }

    @Test
    fun `processor sources never touch docString`() {
        val offenders = File("src/main").walkTopDown().filter { it.isFile && "docString" in it.readText() }.toList()
        assertFalse(offenders.isNotEmpty(), "docString is forbidden: $offenders")
    }
}

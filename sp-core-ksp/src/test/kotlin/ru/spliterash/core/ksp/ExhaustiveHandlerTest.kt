@file:OptIn(org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi::class)

package ru.spliterash.core.ksp

import com.tschuchort.compiletesting.KotlinCompilation.ExitCode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ExhaustiveHandlerTest {
    private val shapes = """
        package x
        import ru.spliterash.core.annotations.ExhaustiveHandler

        @ExhaustiveHandler(ShapeHandler::class)
        sealed interface Shape
        data class Circle(val radius: Int) : Shape
        data class Square(val side: Int) : Shape

        interface ShapeHandler<T : Shape> { fun area(shape: T): Int }
        class CircleHandler : ShapeHandler<Circle> { override fun area(shape: Circle) = 3 * shape.radius * shape.radius }
        class SquareHandler : ShapeHandler<Square> { override fun area(shape: Square) = shape.side * shape.side }
    """.trimIndent()

    @Test
    fun `a handler for every subtype generates a dispatcher that calls the right one`() {
        val run = runKsp(shapes)
        assertEquals(ExitCode.OK, run.result.exitCode, run.result.messages)
        assertTrue("ShapeDispatcher.kt" in run.generatedSources().keys, run.generatedSources().keys.toString())
        val loader = run.result.classLoader
        val dispatcher = loader.loadClass("x.ShapeDispatcher")
        // constructor order is the order of the subtypes by name
        val instance = dispatcher.constructors.single().newInstance(
            loader.loadClass("x.CircleHandler").getDeclaredConstructor().newInstance(),
            loader.loadClass("x.SquareHandler").getDeclaredConstructor().newInstance(),
        )
        val dispatch = dispatcher.methods.single { it.name == "dispatch" }
        val call: (Any, Any) -> Int = { handler, value ->
            handler.javaClass.methods.first { it.name == "area" && it.parameterTypes[0] != Any::class.java }.invoke(handler, value) as Int
        }
        val circle = loader.loadClass("x.Circle").getDeclaredConstructor(Int::class.java).newInstance(2)
        val square = loader.loadClass("x.Square").getDeclaredConstructor(Int::class.java).newInstance(5)
        assertEquals(12, dispatch.invoke(instance, circle, call))
        assertEquals(25, dispatch.invoke(instance, square, call))
    }

    @Test
    fun `a missing handler names the subtype`() {
        val run = runKsp(shapes.replace(Regex("class SquareHandler.*"), ""))
        assertEquals(ExitCode.COMPILATION_ERROR, run.result.exitCode, run.result.messages)
        assertTrue("the subtype Square has no ShapeHandler<Square>" in run.result.messages, run.result.messages)
    }

    @Test
    fun `two handlers for one subtype name both classes`() {
        val run = runKsp(shapes + "\nclass OtherCircleHandler : ShapeHandler<Circle> { override fun area(shape: Circle) = 0 }\n")
        assertEquals(ExitCode.COMPILATION_ERROR, run.result.exitCode, run.result.messages)
        assertTrue("the subtype Circle has two handlers" in run.result.messages && "x.CircleHandler" in run.result.messages && "x.OtherCircleHandler" in run.result.messages, run.result.messages)
    }

    @Test
    fun `a new subtype added later without a handler fails the build`() {
        val run = runKsp(shapes + "\ndata class Triangle(val base: Int) : Shape\n")
        assertEquals(ExitCode.COMPILATION_ERROR, run.result.exitCode, run.result.messages)
        assertTrue("Triangle" in run.result.messages, run.result.messages)
    }
}

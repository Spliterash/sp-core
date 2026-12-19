package ru.spliterash.core.annotations

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.objectweb.asm.AnnotationVisitor
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes

class AnnotationBytecodeTest {
    class Sample {
        @Action
        fun act() = Unit
    }

    @Test
    fun `Action lives in RuntimeInvisibleAnnotations`() {
        val visible = mutableListOf<String>()
        val invisible = mutableListOf<String>()
        val bytes = Sample::class.java.classLoader.getResourceAsStream(Sample::class.java.name.replace('.', '/') + ".class")!!.readBytes()
        ClassReader(bytes).accept(object : ClassVisitor(Opcodes.ASM9) {
            override fun visitMethod(a: Int, n: String, d: String, s: String?, e: Array<out String>?) =
                object : MethodVisitor(Opcodes.ASM9) {
                    override fun visitAnnotation(desc: String, vis: Boolean): AnnotationVisitor? {
                        (if (vis) visible else invisible) += desc
                        return null
                    }
                }
        }, 0)
        assertTrue("Lru/spliterash/core/annotations/Action;" in invisible, "invisible=$invisible")
        assertEquals(emptyList<String>(), visible)
    }
}

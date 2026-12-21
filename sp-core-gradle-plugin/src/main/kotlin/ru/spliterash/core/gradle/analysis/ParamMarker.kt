package ru.spliterash.core.gradle.analysis

import org.objectweb.asm.Type
import org.objectweb.asm.tree.AbstractInsnNode
import org.objectweb.asm.tree.LabelNode

/** Marker source of a method parameter value; [self] marks `this`. */
internal class ParamMarker(val type: Type, val self: Boolean = false) : AbstractInsnNode(-1) {
    override fun getType(): Int = -1
    override fun accept(methodVisitor: org.objectweb.asm.MethodVisitor) {}
    override fun clone(clonedLabels: MutableMap<LabelNode, LabelNode>): AbstractInsnNode = ParamMarker(type, self)
}

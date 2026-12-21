package ru.spliterash.core.gradle.analysis

import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import org.objectweb.asm.tree.AbstractInsnNode
import org.objectweb.asm.tree.LabelNode
import org.objectweb.asm.tree.TypeInsnNode
import org.objectweb.asm.tree.analysis.Frame
import org.objectweb.asm.tree.analysis.SourceInterpreter
import org.objectweb.asm.tree.analysis.SourceValue

/** Tracks where values come from and keeps that through copies, so a rethrown local still points at its origin. */
internal class OriginInterpreter : SourceInterpreter(Opcodes.ASM9) {
    override fun copyOperation(insn: AbstractInsnNode, value: SourceValue): SourceValue = value

    // A cast does not change where a value was created; a cast of an unknown value is the best static type there is.
    override fun unaryOperation(insn: AbstractInsnNode, value: SourceValue): SourceValue =
        if (insn.opcode == Opcodes.CHECKCAST && value.insns.all { (it is TypeInsnNode && it.opcode == Opcodes.NEW) || it is LabelNode }) value
        else super.unaryOperation(insn, value)
    override fun newExceptionValue(tryCatchBlock: org.objectweb.asm.tree.TryCatchBlockNode, handlerFrame: Frame<SourceValue>, exceptionType: Type): SourceValue =
        SourceValue(1, tryCatchBlock.handler)
    override fun newParameterValue(isInstanceMethod: Boolean, local: Int, type: Type): SourceValue = SourceValue(type.size, ParamMarker(type, isInstanceMethod && local == 0))
}

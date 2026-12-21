package ru.spliterash.core.gradle.analysis

import org.objectweb.asm.Handle
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import org.objectweb.asm.tree.AbstractInsnNode
import org.objectweb.asm.tree.FieldInsnNode
import org.objectweb.asm.tree.InsnList
import org.objectweb.asm.tree.InsnNode
import org.objectweb.asm.tree.InvokeDynamicInsnNode
import org.objectweb.asm.tree.LabelNode
import org.objectweb.asm.tree.LineNumberNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.TypeInsnNode
import org.objectweb.asm.tree.analysis.Analyzer
import org.objectweb.asm.tree.analysis.AnalyzerException
import org.objectweb.asm.tree.analysis.Frame
import org.objectweb.asm.tree.analysis.SourceValue

internal class MethodFactsBuilder(private val index: ClassIndex, private val listeners: EventListeners) {
    private val api = ApiTypes(index)

    fun build(ref: MethodRef): MethodFacts? {
        val owner = index.byName[ref.owner] ?: return null
        val method = index.method(ref.owner, ref.name, ref.desc) ?: return null
        if (method.instructions.size() == 0) return null
        val frames = try {
            Analyzer(OriginInterpreter()).analyze(ref.owner, method)
        } catch (e: AnalyzerException) {
            return MethodFacts(ref, emptyList(), emptyList(), listOf(Problem(ref.owner, ref.name, owner.sourceFile, 0, "bytecode could not be analysed: ${e.message}")))
        }
        val insns = method.instructions
        val lines = lineTable(insns)
        val handlers = method.tryCatchBlocks.map { Triple(insns.indexOf(it.start), insns.indexOf(it.end), Handler(insns.indexOf(it.handler), it.type)) }
        fun covering(i: Int) = handlers.filter { i >= it.first && i < it.second }.map { it.third }

        val sites = ArrayList<Site>()
        val abstractThrows = ArrayList<Problem>()
        val opaque = ArrayList<Problem>()
        fun problem(i: Int, message: String) = Problem(ref.owner, ref.name, owner.sourceFile, lines[i], message)

        for (i in 0 until insns.size()) {
            val frame = frames[i] ?: continue
            val insn = insns[i]
            when {
                insn.opcode == Opcodes.ATHROW -> {
                    val direct = LinkedHashSet<String>()
                    val rethrows = LinkedHashSet<Int>()
                    for (source in frame.top().insns) {
                        when (val origin = originOf(source, insns)) {
                            is Origin.Caught -> rethrows += origin.handler
                            is Origin.Created -> if (api.isError(origin.type)) direct += origin.type
                            is Origin.Static -> when (val v = api.classify(origin.type)) {
                                is ApiTypes.Verdict.Concrete -> direct += v.classes
                                ApiTypes.Verdict.Abstract -> abstractThrows += problem(i, "throws a value of abstract type ${origin.type.replace('/', '.')}")
                                ApiTypes.Verdict.Opaque -> opaque += problem(i, "opaque throw of ${origin.type.replace('/', '.')}: errors are not derived")
                                ApiTypes.Verdict.Ignored -> Unit
                            }
                            Origin.None -> Unit
                        }
                    }
                    sites += ThrowSite(covering(i), lines[i], direct, rethrows)
                }
                insn is MethodInsnNode -> {
                    if (isThrowOnFailure(insn) && !isCoroutineStateMachine(ref)) {
                        opaque += problem(i, "Result.getOrThrow() rethrows a value of unknown origin: errors are not derived")
                    }
                    val targets = callTargets(insn, frame, ref.receiver)
                    if (targets.isNotEmpty()) sites += CallSite(covering(i), lines[i], targets)
                }
                insn is InvokeDynamicInsnNode -> {
                    val impl = lambdaImplementation(insn)
                    val targets = impl?.let { handleTargets(it) }.orEmpty()
                    if (targets.isNotEmpty()) sites += CallSite(covering(i), lines[i], targets)
                }
                insn is TypeInsnNode && insn.opcode == Opcodes.NEW && index.isAnonymousOrSynthetic(insn.desc) -> {
                    val targets = index.byName.getValue(insn.desc).methods
                        .filter { it.name != "<init>" && it.name != "<clinit>" && it.instructions.size() > 0 }
                        .map { MethodRef(insn.desc, it.name, it.desc) }
                    if (targets.isNotEmpty()) sites += CallSite(covering(i), lines[i], targets)
                }
            }
        }
        return MethodFacts(ref, sites, abstractThrows, opaque)
    }

    private fun Frame<SourceValue>.top(): SourceValue = getStack(stackSize - 1)

    private fun lineTable(insns: InsnList): IntArray {
        val lines = IntArray(insns.size())
        var current = 0
        for (i in 0 until insns.size()) {
            (insns[i] as? LineNumberNode)?.let { current = it.line }
            lines[i] = current
        }
        return lines
    }

    private sealed interface Origin {
        class Created(val type: String) : Origin
        class Caught(val handler: Int) : Origin
        class Static(val type: String) : Origin
        data object None : Origin
    }

    private fun originOf(source: AbstractInsnNode, insns: InsnList): Origin = when {
        source is LabelNode -> Origin.Caught(insns.indexOf(source))
        source is TypeInsnNode && source.opcode == Opcodes.NEW -> Origin.Created(source.desc)
        source is InsnNode && source.opcode == Opcodes.ACONST_NULL -> Origin.None
        else -> staticTypeOf(source)?.let { Origin.Static(it) } ?: Origin.None
    }

    /** Declared type of the value an instruction (or parameter marker) produces; null for primitives. */
    private fun staticTypeOf(source: AbstractInsnNode): String? = when (source) {
        is ParamMarker -> objectType(source.type)
        is TypeInsnNode -> source.desc
        is MethodInsnNode -> objectType(Type.getReturnType(source.desc))
        is InvokeDynamicInsnNode -> objectType(Type.getReturnType(source.desc))
        is FieldInsnNode -> objectType(Type.getType(source.desc))
        else -> ClassIndex.OBJECT
    }

    private fun objectType(t: Type): String? = if (t.sort == Type.OBJECT) t.internalName else null

    private fun isThrowOnFailure(insn: MethodInsnNode) = insn.owner == "kotlin/ResultKt" && insn.name == "throwOnFailure"

    // The state machine of a suspend function calls throwOnFailure after every resume; that is not a user rethrow.
    private fun isCoroutineStateMachine(ref: MethodRef) = ref.name == "invokeSuspend" || ref.desc.endsWith("Lkotlin/coroutines/Continuation;)Ljava/lang/Object;")

    private fun callTargets(insn: MethodInsnNode, frame: Frame<SourceValue>, receiver: String?): List<MethodRef> {
        if (insn.name == "publishEvent" && insn.owner in PUBLISHERS) {
            val argument = frame.top()
            val types = argument.insns.mapNotNull(::staticTypeOf).ifEmpty { listOf(ClassIndex.OBJECT) }
            return listeners.matching(types)
        }
        // Calls of a method on its own `this` keep what is known about it.
        val self = receiver?.takeIf { insn.opcode != Opcodes.INVOKESTATIC && isSelf(insn, frame) && index.isSubtype(it, insn.owner) }
        return when (insn.opcode) {
            Opcodes.INVOKESTATIC, Opcodes.INVOKESPECIAL -> listOfNotNull(index.implementation(insn.owner, insn.name, insn.desc)?.copy(receiver = self))
            else -> virtualTargets(self ?: insn.owner, insn.name, insn.desc)
        }
    }

    private fun isSelf(insn: MethodInsnNode, frame: Frame<SourceValue>): Boolean {
        val target = frame.getStack(frame.stackSize - 1 - Type.getArgumentTypes(insn.desc).size)
        return (target.insns.singleOrNull() as? ParamMarker)?.self == true
    }

    /** Class hierarchy analysis: every concrete implementation reachable through the declared owner. */
    private fun virtualTargets(owner: String, name: String, desc: String): List<MethodRef> {
        if (owner == ClassIndex.OBJECT || owner.startsWith("[")) return emptyList()
        val candidates = (listOf(owner) + index.subtypes(owner)).filter { it in index.byName && !index.isAbstract(it) }
        val only = candidates.singleOrNull()
        return candidates.mapNotNull { index.implementation(it, name, desc) }.distinct().map { if (only != null && it.owner != only) it.copy(receiver = only) else it }
    }

    private fun lambdaImplementation(insn: InvokeDynamicInsnNode): Handle? {
        val bsm = insn.bsm
        if (bsm.owner != "java/lang/invoke/LambdaMetafactory") return null
        return insn.bsmArgs.getOrNull(1) as? Handle
    }

    private fun handleTargets(h: Handle): List<MethodRef> = when (h.tag) {
        Opcodes.H_INVOKESTATIC, Opcodes.H_INVOKESPECIAL, Opcodes.H_NEWINVOKESPECIAL -> listOfNotNull(index.implementation(h.owner, h.name, h.desc))
        else -> virtualTargets(h.owner, h.name, h.desc)
    }

    private companion object {
        val PUBLISHERS = setOf("org/springframework/context/ApplicationEventPublisher", "org/springframework/context/ApplicationContext")
    }
}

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
import org.objectweb.asm.tree.MethodNode
import org.objectweb.asm.tree.TypeInsnNode
import org.objectweb.asm.tree.analysis.Analyzer
import org.objectweb.asm.tree.analysis.AnalyzerException
import org.objectweb.asm.tree.analysis.Frame
import org.objectweb.asm.tree.analysis.SourceInterpreter
import org.objectweb.asm.tree.analysis.SourceValue

/** A handler of the exception table: [id] is the instruction index of its label, [type] is null for finally/synchronized. */
internal data class Handler(val id: Int, val type: String?)

internal sealed interface Site {
    /** Handlers whose range covers the instruction, in table order. */
    val covering: List<Handler>
    val line: Int
}

/** A throw instruction. [direct] are error classes known without the fixed point; [rethrows] are handlers whose caught set is thrown again. */
internal class ThrowSite(override val covering: List<Handler>, override val line: Int, val direct: Set<String>, val rethrows: Set<Int>) : Site

/** A call (or lambda creation or event publication) with all its possible targets. */
internal class CallSite(override val covering: List<Handler>, override val line: Int, val targets: List<MethodRef>) : Site

internal class Problem(val owner: String, val method: String, val sourceFile: String?, val line: Int, val message: String) {
    val location: String get() = "${owner.replace('/', '.')}.$method (${sourceFile ?: "?"}:$line)"
}

/** What one method contributes to the analysis independently of the other methods. */
internal class MethodFacts(val ref: MethodRef, val sites: List<Site>, val abstractThrows: List<Problem>, val opaqueThrows: List<Problem>)

/** Marker source of a method parameter value. */
internal class ParamMarker(val type: Type) : AbstractInsnNode(-1) {
    override fun getType(): Int = -1
    override fun accept(methodVisitor: org.objectweb.asm.MethodVisitor) {}
    override fun clone(clonedLabels: MutableMap<LabelNode, LabelNode>): AbstractInsnNode = ParamMarker(type)
}

/** Tracks where values come from and keeps that through copies, so a rethrown local still points at its origin. */
private class OriginInterpreter : SourceInterpreter(Opcodes.ASM9) {
    override fun copyOperation(insn: AbstractInsnNode, value: SourceValue): SourceValue = value

    // A cast does not change where a value was created; a cast of an unknown value is the best static type there is.
    override fun unaryOperation(insn: AbstractInsnNode, value: SourceValue): SourceValue =
        if (insn.opcode == Opcodes.CHECKCAST && value.insns.all { (it is TypeInsnNode && it.opcode == Opcodes.NEW) || it is LabelNode }) value
        else super.unaryOperation(insn, value)
    override fun newExceptionValue(tryCatchBlock: org.objectweb.asm.tree.TryCatchBlockNode, handlerFrame: Frame<SourceValue>, exceptionType: Type): SourceValue =
        SourceValue(1, tryCatchBlock.handler)
    override fun newParameterValue(isInstanceMethod: Boolean, local: Int, type: Type): SourceValue = SourceValue(type.size, ParamMarker(type))
}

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
                    val targets = callTargets(insn, frame)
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

    private fun callTargets(insn: MethodInsnNode, frame: Frame<SourceValue>): List<MethodRef> {
        if (insn.name == "publishEvent" && insn.owner in PUBLISHERS) {
            val argument = frame.top()
            val types = argument.insns.mapNotNull(::staticTypeOf).ifEmpty { listOf(ClassIndex.OBJECT) }
            return listeners.matching(types)
        }
        return when (insn.opcode) {
            Opcodes.INVOKESTATIC, Opcodes.INVOKESPECIAL -> listOfNotNull(index.implementation(insn.owner, insn.name, insn.desc))
            else -> virtualTargets(insn.owner, insn.name, insn.desc)
        }
    }

    /** Class hierarchy analysis: every concrete implementation reachable through the declared owner. */
    private fun virtualTargets(owner: String, name: String, desc: String): List<MethodRef> {
        if (owner == ClassIndex.OBJECT || owner.startsWith("[")) return emptyList()
        val candidates = (listOf(owner) + index.subtypes(owner)).filter { it in index.byName && !index.isAbstract(it) }
        return candidates.mapNotNull { index.implementation(it, name, desc) }.distinct()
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

/** Methods annotated with @EventListener / @TransactionalEventListener, matched against the type of a published event. */
internal class EventListeners(private val index: ClassIndex) {
    private class Listener(val ref: MethodRef, val eventType: String)

    private val listeners: List<Listener> by lazy {
        index.byName.values.flatMap { c ->
            c.methods.mapNotNull { m ->
                val annotated = m.visibleAnnotations.orEmpty().any { it.desc in ANNOTATIONS }
                val param = Type.getArgumentTypes(m.desc).firstOrNull()?.takeIf { it.sort == Type.OBJECT }
                if (annotated && param != null) Listener(MethodRef(c.name, m.name, m.desc), param.internalName) else null
            }
        }
    }

    /** A listener matches when its parameter type and the static event type are related in either direction. */
    fun matching(eventTypes: List<String>): List<MethodRef> =
        listeners.filter { l -> eventTypes.any { e -> e == l.eventType || index.isSubtype(l.eventType, e) || index.isSubtype(e, l.eventType) } }.map { it.ref }

    private companion object {
        val ANNOTATIONS = setOf("Lorg/springframework/context/event/EventListener;", "Lorg/springframework/transaction/event/TransactionalEventListener;")
    }
}

/** Classification of a statically typed thrown value against the ApiException hierarchy. */
internal class ApiTypes(private val index: ClassIndex) {
    sealed interface Verdict {
        class Concrete(val classes: Set<String>) : Verdict
        data object Abstract : Verdict
        data object Opaque : Verdict
        data object Ignored : Verdict
    }

    fun isError(type: String): Boolean = index.isSubtype(type, API_EXCEPTION)

    fun classify(type: String): Verdict = when {
        type in OPAQUE -> Verdict.Opaque
        !isError(type) -> Verdict.Ignored
        index.isAbstract(type) -> Verdict.Abstract
        else -> Verdict.Concrete((listOf(type) + index.subtypes(type)).filter { !index.isAbstract(it) }.toCollection(LinkedHashSet()))
    }

    companion object {
        const val API_EXCEPTION = "ru/spliterash/core/annotations/ApiException"
        const val COMMON = "ru/spliterash/core/annotations/CommonErrorException"
        const val DOMAIN = "ru/spliterash/core/annotations/DomainErrorException"
        private val OPAQUE = setOf("java/lang/Throwable", "java/lang/Exception", "java/lang/RuntimeException")
    }
}

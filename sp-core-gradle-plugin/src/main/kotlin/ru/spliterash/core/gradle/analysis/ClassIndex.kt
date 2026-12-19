package ru.spliterash.core.gradle.analysis

import org.objectweb.asm.Opcodes
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.MethodNode

/** A method identified by owner, name and descriptor. [key] is the JVM signature used in the manifest. */
internal data class MethodRef(val owner: String, val name: String, val desc: String) {
    val key: String get() = "$owner.$name$desc"
}

/** Class hierarchy and method lookup (class hierarchy analysis) over the analysed scope. */
internal class ClassIndex(classes: Collection<ClassNode>) {
    val byName: Map<String, ClassNode> = LinkedHashMap<String, ClassNode>().also { m -> classes.forEach { m.putIfAbsent(it.name, it) } }

    private val directSubtypes: Map<String, List<String>> = HashMap<String, MutableList<String>>().also { m ->
        for (c in byName.values) (listOfNotNull(c.superName) + c.interfaces).forEach { m.getOrPut(it) { ArrayList() }.add(c.name) }
    }
    private val supertypeCache = HashMap<String, Set<String>>()
    private val subtypeCache = HashMap<String, Set<String>>()
    private val methodCache = HashMap<String, Map<String, MethodNode>>()

    /** The part of the JDK throwable hierarchy the analysis needs; JDK classes are not in the scope. */
    private val jdkParent = mapOf(
        "java/lang/RuntimeException" to "java/lang/Exception",
        "java/lang/Exception" to "java/lang/Throwable",
        "java/lang/Error" to "java/lang/Throwable",
        "java/lang/Throwable" to "java/lang/Object",
    )

    fun supertypes(name: String): Set<String> = supertypeCache.getOrPut(name) {
        val out = LinkedHashSet<String>()
        val stack = ArrayDeque<String>().apply { add(name) }
        while (stack.isNotEmpty()) {
            val n = stack.removeLast()
            if (!out.add(n)) continue
            val node = byName[n]
            if (node != null) {
                node.superName?.let(stack::add)
                stack.addAll(node.interfaces)
            } else {
                jdkParent[n]?.let(stack::add)
            }
        }
        out
    }

    fun isSubtype(sub: String, sup: String): Boolean = sup == OBJECT || sup in supertypes(sub)

    /** Transitive in-scope subtypes of [name], excluding [name]; works for names outside the scope too. */
    fun subtypes(name: String): Set<String> = subtypeCache.getOrPut(name) {
        val out = LinkedHashSet<String>()
        val stack = ArrayDeque<String>().apply { add(name) }
        while (stack.isNotEmpty()) directSubtypes[stack.removeLast()].orEmpty().forEach { if (out.add(it)) stack.add(it) }
        out
    }

    fun isAbstract(name: String): Boolean = byName[name]?.let { it.access and (Opcodes.ACC_ABSTRACT or Opcodes.ACC_INTERFACE) != 0 } ?: false

    fun method(owner: String, name: String, desc: String): MethodNode? =
        methodCache.getOrPut(owner) { byName[owner]?.methods.orEmpty().associateBy { it.name + it.desc } }[name + desc]

    /** The concrete method that runs for `owner.name desc`: the class chain first, then default methods of interfaces. */
    fun implementation(owner: String, name: String, desc: String): MethodRef? {
        var cur: String? = owner
        while (cur != null) {
            val node = byName[cur] ?: break
            method(cur, name, desc)?.takeIf { it.instructions.size() > 0 }?.let { return MethodRef(cur, name, desc) }
            cur = node.superName
        }
        for (s in supertypes(owner)) {
            if (s == owner || byName[s]?.access?.and(Opcodes.ACC_INTERFACE) == 0) continue
            method(s, name, desc)?.takeIf { it.instructions.size() > 0 }?.let { return MethodRef(s, name, desc) }
        }
        return null
    }

    /** Anonymous, local, Kotlin lambda and coroutine continuation classes: all their methods count as called at creation. */
    fun isAnonymousOrSynthetic(name: String): Boolean {
        val c = byName[name] ?: return false
        return c.access and Opcodes.ACC_SYNTHETIC != 0 ||
            c.innerClasses.any { it.name == name && it.outerName == null } ||
            c.superName in KOTLIN_LAMBDA_SUPERS
    }

    companion object {
        const val OBJECT = "java/lang/Object"
        private val KOTLIN_LAMBDA_SUPERS = setOf(
            "kotlin/jvm/internal/Lambda",
            "kotlin/coroutines/jvm/internal/SuspendLambda",
            "kotlin/coroutines/jvm/internal/RestrictedSuspendLambda",
            "kotlin/coroutines/jvm/internal/ContinuationImpl",
            "kotlin/coroutines/jvm/internal/RestrictedContinuationImpl",
        )
    }
}

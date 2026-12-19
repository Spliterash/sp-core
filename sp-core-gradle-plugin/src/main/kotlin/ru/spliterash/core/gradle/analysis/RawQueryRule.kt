package ru.spliterash.core.gradle.analysis

import org.objectweb.asm.Type
import org.objectweb.asm.tree.AnnotationNode
import org.objectweb.asm.tree.LineNumberNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.MethodNode

/**
 * Query strings are not part of the model: HQL, JPQL and native SQL are checked by nothing at build time. Application code
 * builds queries with the Criteria API; the only place for SQL text is `ru.spliterash.core.internal.sql` of sp-core.
 */
internal object RawQueryRule {
    private const val ALLOWED_PACKAGE = "ru/spliterash/core/internal/sql/"
    private val PERSISTENCE_OWNERS = listOf("jakarta/persistence/", "org/hibernate/")
    private val QUERY_ANNOTATIONS = setOf(
        "Lorg/springframework/data/jpa/repository/Query;",
        "Ljakarta/persistence/NamedQuery;", "Ljakarta/persistence/NamedNativeQuery;",
        "Lorg/hibernate/annotations/NamedQuery;", "Lorg/hibernate/annotations/NamedNativeQuery;",
    )

    fun check(scope: Scope): List<Problem> = scope.artifacts.flatMap { it.classes }
        .filterNot { it.name.startsWith(ALLOWED_PACKAGE) }
        .flatMap { c ->
            c.methods.flatMap { m ->
                val annotated = (m.visibleAnnotations.orEmpty() + m.invisibleAnnotations.orEmpty())
                    .filter { it.desc in QUERY_ANNOTATIONS }
                    .map { problem(c.name, c.sourceFile, m, 0, "@${simple(it)} holds a query string") }
                annotated + m.instructions.filterIsInstance<MethodInsnNode>().filter(::createsFromString).map { call ->
                    problem(c.name, c.sourceFile, m, lineOf(m, call), "${call.owner.substringAfterLast('/')}.${call.name}(String)")
                }
            }
        }

    private fun createsFromString(call: MethodInsnNode): Boolean =
        PERSISTENCE_OWNERS.any(call.owner::startsWith) && call.name.startsWith("create") && call.name.contains("Query") &&
            Type.getArgumentTypes(call.desc).firstOrNull()?.descriptor == "Ljava/lang/String;"

    private fun simple(a: AnnotationNode) = a.desc.removePrefix("L").removeSuffix(";").substringAfterLast('/')

    private fun lineOf(method: MethodNode, call: MethodInsnNode): Int {
        var line = 0
        for (insn in method.instructions) {
            if (insn is LineNumberNode) line = insn.line
            if (insn === call) break
        }
        return line
    }

    private fun problem(owner: String, file: String?, method: MethodNode, line: Int, what: String) =
        Problem(owner, method.name, file, line, "raw query: $what; build it with the Criteria API")
}

package ru.spliterash.core.gradle.analysis

import org.objectweb.asm.tree.AnnotationNode
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.MethodNode

internal enum class OperationKind { MUTATION, ACTION }

/** A method the analysis starts from. [field] is the Mutation field name; null for actions. */
internal class EntryPoint(val kind: OperationKind, val field: String?, val method: MethodRef)

internal object EntryPoints {
    const val MUTATION_MAPPING = "Lorg/springframework/graphql/data/method/annotation/MutationMapping;"
    const val SCHEMA_MAPPING = "Lorg/springframework/graphql/data/method/annotation/SchemaMapping;"
    const val ACTION = "Lru/spliterash/core/annotations/Action;"

    fun find(index: ClassIndex): List<EntryPoint> = index.byName.values.flatMap { c -> c.methods.mapNotNull { entryOf(c, it) } }
        .sortedWith(compareBy({ it.kind }, { it.field ?: "" }, { it.method.key }))

    private fun entryOf(c: ClassNode, m: MethodNode): EntryPoint? {
        val visible = m.visibleAnnotations.orEmpty()
        val ref = MethodRef(c.name, m.name, m.desc)
        visible.firstOrNull { it.desc == MUTATION_MAPPING }?.let { a ->
            return EntryPoint(OperationKind.MUTATION, a.string("name") ?: a.string("value") ?: m.name, ref)
        }
        visible.firstOrNull { it.desc == SCHEMA_MAPPING }?.let { a ->
            val typeName = a.string("typeName") ?: c.visibleAnnotations.orEmpty().firstOrNull { it.desc == SCHEMA_MAPPING }?.string("typeName")
            if (typeName == "Mutation") return EntryPoint(OperationKind.MUTATION, a.string("field") ?: a.string("value") ?: m.name, ref)
        }
        if (m.invisibleAnnotations.orEmpty().any { it.desc == ACTION }) return EntryPoint(OperationKind.ACTION, null, ref)
        return null
    }

    /** Non-blank string value of an annotation attribute, or null when it is absent or empty. */
    private fun AnnotationNode.string(name: String): String? {
        val values = values ?: return null
        for (i in 0 until values.size step 2) if (values[i] == name) return (values[i + 1] as? String)?.takeIf { it.isNotEmpty() }
        return null
    }
}

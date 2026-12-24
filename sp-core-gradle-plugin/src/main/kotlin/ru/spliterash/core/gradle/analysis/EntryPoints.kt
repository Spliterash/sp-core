package ru.spliterash.core.gradle.analysis

import org.objectweb.asm.tree.AnnotationNode
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.MethodNode

internal object EntryPoints {
    const val MUTATION_MAPPING = "Lorg/springframework/graphql/data/method/annotation/MutationMapping;"
    const val SCHEMA_MAPPING = "Lorg/springframework/graphql/data/method/annotation/SchemaMapping;"
    const val ACTION = "Lru/spliterash/core/annotations/Action;"

    /** The mutation that undoes a change group; it is there as soon as one entity can be restored. */
    const val ROLLBACK = "rollbackChangeGroup"
    private const val ROLLBACK_CLASS = "ru.spliterash.core.graphql.ChangeGroupRollback"

    fun find(index: ClassIndex, model: ApiModel = ApiModel.EMPTY): List<EntryPoint> =
        (index.byName.values.flatMap { c -> c.methods.mapNotNull { entryOf(c, it) } } + generated(index, model))
            .sortedWith(compareBy({ it.kind }, { it.field ?: "" }, { it.method.key }))

    /** The mutations the KSP processor generated: the index names the class and method of each. */
    private fun generated(index: ClassIndex, model: ApiModel): List<EntryPoint> = (model.operations + if (model.restorable) listOf(OpM(ROLLBACK, ROLLBACK_CLASS, "rollback")) else emptyList()).map { op ->
        val cls = index.byName[op.className.replace('.', '/')] ?: throw SpCoreAnalysisException("The generated class ${op.className} of mutation ${op.field} is not on the analysed classpath")
        val method = cls.methods.firstOrNull { it.name == op.method && (it.access and org.objectweb.asm.Opcodes.ACC_SYNTHETIC) == 0 && (it.access and org.objectweb.asm.Opcodes.ACC_BRIDGE) == 0 }
            ?: throw SpCoreAnalysisException("The generated class ${op.className} has no method ${op.method}")
        EntryPoint(OperationKind.MUTATION, op.field, MethodRef(cls.name, method.name, method.desc))
    }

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

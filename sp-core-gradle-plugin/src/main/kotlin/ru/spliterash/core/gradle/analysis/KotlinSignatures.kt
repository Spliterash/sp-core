package ru.spliterash.core.gradle.analysis

import org.objectweb.asm.tree.AnnotationNode
import org.objectweb.asm.tree.ClassNode
import kotlin.metadata.KmClassifier
import kotlin.metadata.KmFunction
import kotlin.metadata.KmType
import kotlin.metadata.isNullable
import kotlin.metadata.jvm.KotlinClassMetadata
import kotlin.metadata.jvm.signature

/** A Kotlin type from the metadata of a class: the class name with dots (`a.Outer.Inner`), nullability and type arguments. */
internal class KType(val className: String, val nullable: Boolean, val arguments: List<KType>)

/** The Kotlin signature of a function: the types the JVM descriptor has erased (nullability, generics). */
internal class KFunction(val name: String, val parameters: List<Pair<String, KType>>, val returnType: KType)

/** Reads `@kotlin.Metadata` of compiled classes with kotlin-metadata-jvm. */
internal object KotlinSignatures {
    private val cache = java.util.WeakHashMap<ClassNode, Map<String, KFunction>>()

    /** The function of [node] with the JVM name and descriptor of [methodName] and [desc], or null for a Java class. */
    fun function(node: ClassNode, methodName: String, desc: String): KFunction? = functions(node)[methodName + desc]

    private fun functions(node: ClassNode): Map<String, KFunction> = cache.getOrPut(node) {
        val meta = node.visibleAnnotations.orEmpty().firstOrNull { it.desc == "Lkotlin/Metadata;" } ?: return@getOrPut emptyMap()
        val kmFunctions: List<KmFunction> = when (val m = KotlinClassMetadata.readStrict(metadata(meta))) {
            is KotlinClassMetadata.Class -> m.kmClass.functions
            is KotlinClassMetadata.FileFacade -> m.kmPackage.functions
            else -> emptyList()
        }
        kmFunctions.mapNotNull { f -> f.signature?.let { (it.name + it.descriptor) to function(f) } }.toMap()
    }

    private fun function(f: KmFunction) = KFunction(f.name, f.valueParameters.map { it.name to type(it.type) }, type(f.returnType))

    private fun type(t: KmType): KType {
        val c = (t.classifier as? KmClassifier.Class)?.name ?: "kotlin/Any"
        return KType(c.replace('/', '.'), t.isNullable, t.arguments.mapNotNull { it.type?.let(::type) })
    }

    @Suppress("UNCHECKED_CAST")
    private fun metadata(a: AnnotationNode): Metadata {
        val values = a.values.orEmpty().chunked(2).associate { (k, v) -> k as String to v }
        fun ints(k: String) = (values[k] as? List<Int>)?.toIntArray() ?: intArrayOf()
        fun strings(k: String) = (values[k] as? List<String>)?.toTypedArray() ?: emptyArray()
        return Metadata(
            kind = values["k"] as? Int ?: 1, metadataVersion = ints("mv"), data1 = strings("d1"), data2 = strings("d2"),
            extraString = values["xs"] as? String ?: "", packageName = values["pn"] as? String ?: "", extraInt = values["xi"] as? Int ?: 0,
        )
    }
}

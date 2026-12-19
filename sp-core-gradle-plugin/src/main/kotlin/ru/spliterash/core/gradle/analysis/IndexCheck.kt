package ru.spliterash.core.gradle.analysis

import org.objectweb.asm.tree.AnnotationNode
import org.objectweb.asm.tree.ClassNode

/** Every artifact that uses sp-core annotations must carry the index the KSP processor writes, in the plugin's version. */
internal object IndexCheck {
    private const val ANNOTATIONS_PACKAGE = "Lru/spliterash/core/annotations/"
    private val NAMES = setOf("Api", "Input", "Hidden", "Restricted", "Connection", "Action", "EntityReference", "Meta", "Templated", "Searchable", "ApiQuery", "ApiSubscription")
    private val VERSION = Regex("\"spCoreVersion\":\"([^\"]*)\"")

    fun check(scope: Scope, version: String): List<String> = scope.artifacts.mapNotNull { artifact ->
        if (artifact.classes.none(::usesAnnotations)) return@mapNotNull null
        val versions = artifact.indexes.mapNotNull { VERSION.find(it)?.groupValues?.get(1) }
        when {
            versions.isEmpty() ->
                "Module ${artifact.name} uses sp-core annotations but has no sp-core index (META-INF/sp-core/index/*.json); apply the plugin 'io.github.spliterash.spcore' to it"
            versions.any { it != version } ->
                "Module ${artifact.name} has an sp-core index of version ${versions.first { it != version }} but the plugin is $version; rebuild the module with the same plugin version"
            else -> null
        }
    }

    private fun usesAnnotations(c: ClassNode): Boolean {
        val all = c.visibleAnnotations.orEmpty() + c.invisibleAnnotations.orEmpty() +
            c.fields.flatMap { it.visibleAnnotations.orEmpty() + it.invisibleAnnotations.orEmpty() } +
            c.methods.flatMap { it.visibleAnnotations.orEmpty() + it.invisibleAnnotations.orEmpty() }
        return all.any(::isSpCore)
    }

    private fun isSpCore(a: AnnotationNode) = a.desc.startsWith(ANNOTATIONS_PACKAGE) && a.desc.removePrefix(ANNOTATIONS_PACKAGE).removeSuffix(";") in NAMES
}

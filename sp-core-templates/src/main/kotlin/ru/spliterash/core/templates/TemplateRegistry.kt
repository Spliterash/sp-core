package ru.spliterash.core.templates

import org.springframework.core.ResolvableType
import org.springframework.core.annotation.AnnotatedElementUtils
import org.springframework.aop.support.AopUtils
import ru.spliterash.core.annotations.Template

/** The `@Template` components of the application. */
class TemplateRegistry(definitions: List<TemplateDefinition<*, *>>) {
    @Suppress("UNCHECKED_CAST")
    val templates: Map<String, TemplateInfo> = definitions.associate { bean ->
        val type = AopUtils.getTargetClass(bean)
        val annotation = AnnotatedElementUtils.findMergedAnnotation(type, Template::class.java) ?: error("${type.name} implements TemplateDefinition but is not marked @Template")
        val generic = ResolvableType.forClass(type).`as`(TemplateDefinition::class.java)
        annotation.name to TemplateInfo(
            annotation.name, annotation.revision, bean as TemplateDefinition<Any, Any>, annotation.generates.toList(),
            generic.getGeneric(0).resolve()!!, generic.getGeneric(1).resolve()!!,
        )
    }

    operator fun get(name: String): TemplateInfo = templates[name] ?: throw TemplateGraphException(name, "no such template; known: ${templates.keys.sorted()}")

    /** The templates that generate [type]. */
    fun generating(type: Class<*>): List<TemplateInfo> = templates.values.filter { t -> t.generates.any { it.java.isAssignableFrom(type) } }
}

package ru.spliterash.core.templates

import kotlin.reflect.KClass

/** What the runtime knows of one template. */
class TemplateInfo(
    val name: String,
    val revision: Int,
    val definition: TemplateDefinition<Any, Any>,
    val generates: List<KClass<*>>,
    val paramsClass: Class<*>,
    val settingsClass: Class<*>,
) {
    val instanceName get() = name + "TemplateInstance"
    val settingsName get() = name + "TemplateSettings"
}

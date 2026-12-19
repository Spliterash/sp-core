package ru.spliterash.core.annotations

import kotlin.reflect.KClass

/**
 * Declares a template: a Spring component that implements `TemplateDefinition<Params, Settings>`. The [name] gives the API its types
 * (`<name>TemplateInstance`, `<name>TemplateParams`, `<name>TemplateSettings`), [revision] marks the instances applied by an older
 * version of the code as stale, and [generates] lists the entities the template creates; each must be marked [Templated].
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.CLASS)
public annotation class Template(
    /** The name of the template in the API. */
    val name: String,
    /** The revision of the code; an instance applied by an older one is stale. */
    val revision: Int = 1,
    /** The entities the template creates. */
    val generates: Array<KClass<*>>,
)

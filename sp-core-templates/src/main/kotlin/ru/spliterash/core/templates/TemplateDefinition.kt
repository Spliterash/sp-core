package ru.spliterash.core.templates

/** A template: the typed parameters of an instance and the settings of the template give the desired graph. */
interface TemplateDefinition<P : Any, S : Any> {
    /** The settings a new installation starts with. */
    fun defaultSettings(): S

    /** Describes the graph; pure: the same parameters and settings give the same keys. */
    fun GraphBuilder.desiredGraph(params: P, settings: S)

    /** Rules of the parameters; the paths are relative to them. */
    fun violations(params: P): List<ru.spliterash.core.annotations.Violation> = emptyList()

    /** Rules of the parameters that also read the settings of the template; what the runtime calls. */
    fun violations(params: P, settings: S): List<ru.spliterash.core.annotations.Violation> = violations(params)

    /** Rules of the settings; the paths are relative to them. */
    fun settingsViolations(settings: S): List<ru.spliterash.core.annotations.Violation> = emptyList()
}

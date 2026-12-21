package ru.spliterash.core.ksp

import com.google.devtools.ksp.processing.Resolver

/**
 * SPI of the modules that add directives to the schema (`@restricted`, `@templated`, `@meta`, `@stateMachine`).
 * An implementation is registered in `META-INF/services/ru.spliterash.core.ksp.SchemaDirectiveContributor` of a jar on the
 * processor classpath. The contribution is written into the module index; step 2 declares the definitions and applies them.
 * The result must depend only on the [model] and the declarations of the [resolver], so the build stays reproducible.
 */
interface SchemaDirectiveContributor {
    fun contribute(resolver: Resolver, model: ModuleModel): DirectiveContribution
}

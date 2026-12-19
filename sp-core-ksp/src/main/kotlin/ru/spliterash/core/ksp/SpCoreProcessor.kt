package ru.spliterash.core.ksp

import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessor
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.symbol.KSAnnotated

internal class SpCoreProcessor(
    private val environment: SymbolProcessorEnvironment,
    private val generators: List<SpCoreGenerator>,
) : SymbolProcessor {
    override fun process(resolver: Resolver): List<KSAnnotated> =
        generators.flatMap { it.process(resolver, environment) }

    override fun finish() = generators.forEach { it.finish(environment) }
}

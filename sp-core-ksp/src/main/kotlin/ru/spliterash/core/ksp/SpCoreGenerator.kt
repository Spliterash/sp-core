package ru.spliterash.core.ksp

import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.symbol.KSAnnotated

/**
 * One generator of the processor. The processor calls [process] in every round and [finish] once.
 *
 * Generators must not read KDoc or source text: output depends on types, names and annotations only.
 */
interface SpCoreGenerator {
    /** Handles one round; returns the symbols that cannot be resolved yet. */
    fun process(resolver: Resolver, environment: SymbolProcessorEnvironment): List<KSAnnotated>

    /** Writes the files that need all rounds' results. */
    fun finish(environment: SymbolProcessorEnvironment) {}
}

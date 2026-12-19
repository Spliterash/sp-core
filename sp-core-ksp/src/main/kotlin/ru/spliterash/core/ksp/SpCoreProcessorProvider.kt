package ru.spliterash.core.ksp

import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessor
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.processing.SymbolProcessorProvider
import com.google.devtools.ksp.symbol.KSAnnotated

/** Entry point of the sp-core KSP2 processor, registered through `META-INF/services`. */
class SpCoreProcessorProvider(private val contributors: List<SchemaDirectiveContributor>? = null) : SymbolProcessorProvider {
    override fun create(environment: SymbolProcessorEnvironment): SymbolProcessor {
        val module = environment.options[OPTION_MODULE]
        val version = environment.options[OPTION_VERSION]
        val missing = listOfNotNull(OPTION_MODULE.takeIf { module == null }, OPTION_VERSION.takeIf { version == null })
        if (missing.isNotEmpty()) {
            environment.logger.error(
                "sp-core KSP processor needs the option(s) ${missing.joinToString()}; apply the Gradle plugin 'io.github.spliterash.spcore' to the module",
            )
            return NoOpProcessor
        }
        return SpCoreProcessor(environment, listOf(contributors?.let { ModuleIndexGenerator(module!!, version!!, it) } ?: ModuleIndexGenerator(module!!, version!!)))
    }

    companion object {
        const val OPTION_MODULE = "spcore.module"
        const val OPTION_VERSION = "spcore.version"
    }

    private object NoOpProcessor : SymbolProcessor {
        override fun process(resolver: Resolver): List<KSAnnotated> = emptyList()
    }
}

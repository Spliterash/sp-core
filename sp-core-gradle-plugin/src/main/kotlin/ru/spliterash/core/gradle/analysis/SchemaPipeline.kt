package ru.spliterash.core.gradle.analysis

internal class PipelineOutput(val schema: String, val manifest: String, val warnings: List<String>)

/** The whole step 2: index check, call graph analysis, error naming, schema assembly and manifest. */
internal object SchemaPipeline {
    fun run(scope: Scope, version: String): PipelineOutput {
        val indexProblems = IndexCheck.check(scope, version)
        if (indexProblems.isNotEmpty()) throw SpCoreAnalysisException(indexProblems.joinToString("\n"))

        val rawQueries = RawQueryRule.check(scope)
        if (rawQueries.isNotEmpty()) {
            throw SpCoreAnalysisException(rawQueries.joinToString("\n") { "${it.location}: ${it.message}" })
        }

        val analysis = CallGraphAnalyzer(scope.index).analyze(EntryPoints.find(scope.index))
        val errors = ErrorRegistry.build(analysis.operations, scope.index)
        val schema = SchemaAssembler.assemble(scope.fragments, analysis.operations, errors)
        return PipelineOutput(schema, ManifestWriter.write(version, analysis.operations, errors), analysis.warnings)
    }
}

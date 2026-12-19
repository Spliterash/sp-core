package ru.spliterash.core.gradle.analysis

/** [searchIndexes] is static SQL for pg-schema-diff: the trigram indexes the `search` filter and the global search need. */
internal class PipelineOutput(val schema: String, val manifest: String, val warnings: List<String>, val report: String = "", val searchIndexes: String = "")

/** The whole step 2: index check, call graph analysis, error naming, schema assembly and manifest. */
internal object SchemaPipeline {
    fun run(scope: Scope, version: String): PipelineOutput {
        val indexProblems = IndexCheck.check(scope, version)
        if (indexProblems.isNotEmpty()) throw SpCoreAnalysisException(indexProblems.joinToString("\n"))

        val rawQueries = RawQueryRule.check(scope)
        if (rawQueries.isNotEmpty()) {
            throw SpCoreAnalysisException(rawQueries.joinToString("\n") { "${it.location}: ${it.message}" })
        }

        val model = ApiModel.load(scope)
        val analysis = CallGraphAnalyzer(scope.index).analyze(EntryPoints.find(scope.index, model))
        val errors = ErrorRegistry.build(analysis.operations, scope.index, model)
        val generated = ApiSchemaBuilder.build(model).takeIf { it.isNotEmpty() }?.let { listOf(Fragment("sp-core", "generated/api.graphqls", it)) }.orEmpty()
        val contributed = model.directives.definitions.takeIf { it.isNotEmpty() }?.let { listOf(Fragment("sp-core", "generated/directives.graphqls", it.joinToString("\n"))) }.orEmpty()
        val schema = SchemaAssembler.assemble(scope.fragments + generated + contributed, analysis.operations, errors, MappingReader.read(scope.index, model), model.directives.applications)
        return PipelineOutput(schema, ManifestWriter.write(version, analysis.operations, errors, model), analysis.warnings, ErrorReport.render(analysis, errors), searchIndexes(model))
    }

    private fun snake(name: String) = name.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").lowercase()

    private fun searchIndexes(model: ApiModel): String = model.entities.sortedBy { it.table }.flatMap { e ->
        e.searchable.sorted().map { field ->
            val column = snake(field)
            "CREATE INDEX \"${e.table}_${column}_trgm_idx\" ON \"${e.table}\" USING gin (\"$column\" gin_trgm_ops);"
        }
    }.joinToString("\n", postfix = "\n").takeIf { it.isNotBlank() } ?: ""
}

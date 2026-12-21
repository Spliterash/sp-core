package ru.spliterash.core.gradle.analysis

/** [searchIndexes] is static SQL for pg-schema-diff: the trigram indexes the `search` filter and the global search need. */
internal class PipelineOutput(val schema: String, val manifest: String, val warnings: List<String>, val report: String = "", val searchIndexes: String = "")

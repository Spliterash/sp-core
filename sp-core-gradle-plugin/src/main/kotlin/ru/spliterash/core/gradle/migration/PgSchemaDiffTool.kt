package ru.spliterash.core.gradle.migration

import java.io.File

/** How `pg-schema-diff` is run: the pinned image built from its sources, or a CLI binary that is already installed. */
internal sealed interface PgSchemaDiffTool {
    data object Docker : PgSchemaDiffTool
    data class Binary(val file: File) : PgSchemaDiffTool
}

package ru.spliterash.core.gradle.migration

import org.gradle.api.Action
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import javax.inject.Inject

/** `spCore { migrations { ... } }` of an application project. */
abstract class SpCoreExtension @Inject constructor(private val migrationsExtension: SpCoreMigrationsExtension) {
    fun migrations(action: Action<SpCoreMigrationsExtension>) = action.execute(migrationsExtension)
}

abstract class SpCoreMigrationsExtension {
    /** Packages scanned for `@Entity`; the audit revision entity of sp-core is always included. */
    abstract val basePackages: ListProperty<String>

    /** Where the Flyway files live; default `src/main/resources/db/migration`. */
    abstract val directory: DirectoryProperty

    /** A `pg-schema-diff` binary to use instead of the pinned Docker image. */
    abstract val pgSchemaDiffBinary: RegularFileProperty

    /** Extra arguments of `pg-schema-diff plan` (for example `--disable-plan-validation`, see docs/adr/0001-pg-schema-diff.md). */
    abstract val planArguments: ListProperty<String>

    /** The PostgreSQL image of the throw-away databases. */
    abstract val postgresImage: Property<String>
}

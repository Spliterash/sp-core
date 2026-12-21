package ru.spliterash.core.gradle.migration

import org.gradle.api.Action
import javax.inject.Inject

/** `spCore { migrations { ... } }` of an application project. */
abstract class SpCoreExtension @Inject constructor(private val migrationsExtension: SpCoreMigrationsExtension) {
    fun migrations(action: Action<SpCoreMigrationsExtension>) = action.execute(migrationsExtension)
}

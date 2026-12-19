package ru.spliterash.core.gradle

import org.gradle.api.artifacts.component.ComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier

/**
 * Which runtime-classpath components are analysed: every project of the build tree (also of included builds, which is
 * why no path-based filter is used) and the published sp-core artifacts. Everything else is third-party code.
 */
internal object ScopeFilter {
    const val GROUP = "io.github.spliterash.spcore"

    fun accepts(id: ComponentIdentifier): Boolean = id is ProjectComponentIdentifier || (id is ModuleComponentIdentifier && id.group == GROUP)
}

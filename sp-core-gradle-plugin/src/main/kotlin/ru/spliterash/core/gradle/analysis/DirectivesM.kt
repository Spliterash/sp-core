package ru.spliterash.core.gradle.analysis

/** What the SchemaDirectiveContributors of the KSP step wrote into the index: SDL definitions and where to apply directives. */
internal class DirectivesM(val definitions: List<String>, val applications: List<Pair<String, String>>) {
    companion object {
        val NONE = DirectivesM(emptyList(), emptyList())
    }
}

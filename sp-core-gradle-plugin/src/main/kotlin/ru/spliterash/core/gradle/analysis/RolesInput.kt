package ru.spliterash.core.gradle.analysis

/** Where the roles are and which of the analysed artifacts is the application itself (the only one that is checked for forbidden annotations). */
internal class RolesInput(val directory: java.io.File?, val project: String?) {
    companion object {
        val NONE = RolesInput(null, null)
    }
}

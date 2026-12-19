package ru.spliterash.core.gradle.analysis

/**
 * GraphQL type name and code of an error class. This repeats the rule of `ru.spliterash.core.annotations.ErrorNames`
 * because the plugin must not depend on runtime modules; both are tested against the same table.
 */
internal object ErrorNaming {
    private const val SUFFIX = "Exception"
    private val wordBoundary = Regex("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])")

    /** [internalName] is a JVM internal name such as `a/b/Outer$NoMoneyException`. */
    fun typeName(internalName: String): String {
        val simple = internalName.substringAfterLast('/').substringAfterLast('$')
        return if (simple.length > SUFFIX.length && simple.endsWith(SUFFIX)) simple.removeSuffix(SUFFIX) else simple
    }

    fun code(typeName: String): String = typeName.split(wordBoundary).joinToString("_") { it.uppercase() }
}

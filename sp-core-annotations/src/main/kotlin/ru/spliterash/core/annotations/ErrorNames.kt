package ru.spliterash.core.annotations

/**
 * The single rule that turns an error class into a GraphQL type name and a code.
 *
 * The simple class name without the `Exception` suffix is the type name (`NoMoneyException` becomes `NoMoney`);
 * the same name in UPPER_SNAKE_CASE is the code (`NO_MONEY`). The Gradle plugin repeats this rule without a
 * dependency on this module; both implementations are checked against the same test table.
 */
public object ErrorNames {
    private const val SUFFIX = "Exception"
    private val wordBoundary = Regex("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])")

    /** GraphQL type name of the error class [type]. */
    public fun typeName(type: Class<*>): String = typeName(type.name)

    /**
     * GraphQL type name for a class name; both `a.b.Outer$Inner` and `Outer.Inner` forms yield `Inner`.
     */
    public fun typeName(className: String): String {
        val simple = className.substringAfterLast('.').substringAfterLast('$')
        return if (simple.length > SUFFIX.length && simple.endsWith(SUFFIX)) simple.removeSuffix(SUFFIX) else simple
    }

    /** UPPER_SNAKE_CASE code for the GraphQL type name [typeName]. */
    public fun code(typeName: String): String = typeName.split(wordBoundary).joinToString("_") { it.uppercase() }
}

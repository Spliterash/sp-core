package ru.spliterash.core.annotations

/** The mapping of the fields of a custom error to GraphQL values; generated for every error class, found with \`ServiceLoader\`. */
public interface ErrorFields<E : Throwable> {
    /** GraphQL type name. */
    public val type: String

    /** The class this serializer is for. */
    public val errorClass: Class<E>

    /** The values of the fields of the GraphQL type. */
    public fun fields(error: E): Map<String, Any?>
}

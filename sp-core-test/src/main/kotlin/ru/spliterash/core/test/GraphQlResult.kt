package ru.spliterash.core.test

/** The result of one query: the data and the errors as the client would see them. */
class GraphQlResult(private val spec: Map<String, Any?>) {
    @Suppress("UNCHECKED_CAST")
    val data: Map<String, Any?>? get() = spec["data"] as Map<String, Any?>?

    @Suppress("UNCHECKED_CAST")
    val errors: List<Map<String, Any?>> get() = (spec["errors"] as List<Map<String, Any?>>?).orEmpty()

    /** The classification of the first error, or null. */
    val classification: String? get() = (errors.firstOrNull()?.get("extensions") as? Map<*, *>)?.get("classification")?.toString()

    /** A key of the extensions of the first error, or null. */
    fun extension(name: String): Any? = (errors.firstOrNull()?.get("extensions") as? Map<*, *>)?.get(name)

    /** A value by dotted path, with list indexes as numbers: `productCategory.products.nodes.0.title`. */
    fun get(path: String): Any? {
        var current: Any? = data
        for (part in path.split('.')) {
            current = when (current) {
                is Map<*, *> -> current[part]
                is List<*> -> current.getOrNull(part.toInt())
                else -> return null
            }
        }
        return current
    }

    /** The member (`__typename`) of the union value at [path]; the document must select `__typename`. */
    fun memberName(path: String): String? = (get(path) as? Map<*, *>)?.get("__typename") as? String

    /**
     * The value at [path] (the only field of the data when null), failing the test unless its `__typename` is [typeName]. The message
     * carries what came instead: the `__typename`, and the `code` and `message` when the document selected them.
     */
    fun expectMember(typeName: String, path: String? = null): Map<String, Any?> {
        val at = path ?: data?.keys?.singleOrNull() ?: throw AssertionError("Expected $typeName but the response has no data: $this")
        val value = get(at) as? Map<*, *> ?: throw AssertionError("Expected $typeName at $at but got ${get(at)}; errors: $errors")
        if (value["__typename"] != typeName) {
            throw AssertionError("Expected $typeName at $at but got ${value["__typename"]} (code=${value["code"]}, message=${value["message"]}): $value")
        }
        @Suppress("UNCHECKED_CAST")
        return value as Map<String, Any?>
    }

    /** [expectMember] by the simple name of [T]. */
    inline fun <reified T : Any> expectMember(path: String? = null): Map<String, Any?> = expectMember(T::class.java.simpleName, path)

    override fun toString() = spec.toString()
}

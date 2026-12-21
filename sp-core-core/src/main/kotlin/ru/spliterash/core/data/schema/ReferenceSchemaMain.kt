package ru.spliterash.core.data.schema

/** `java ... ReferenceSchemaMain --url U --user X --password Y --packages a.b,c.d`: how the Gradle migration tasks run [ReferenceSchema]. */
object ReferenceSchemaMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val options = args.toList().chunked(2).associate { (key, value) -> key.removePrefix("--") to value }
        fun option(name: String) = options[name] ?: error("missing --$name")
        ReferenceSchema.build(option("url"), option("user"), option("password"), option("packages").split(',').filter { it.isNotBlank() })
    }
}

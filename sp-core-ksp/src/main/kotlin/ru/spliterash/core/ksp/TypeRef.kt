package ru.spliterash.core.ksp

/**
 * A type in the API. [name] is the GraphQL scalar or type name, [fqn] the Kotlin class (for ENUM, ENTITY, OBJECT, POLY) and
 * [list] tells that the property is a list of it.
 */
data class TypeRef(val kind: Kind, val name: String, val fqn: String, val list: Boolean, val nullable: Boolean) {
    /** The Kotlin type of one element (nullable when the property is a non-list nullable). */
    val kotlinElement: String
        get() = when (kind) {
            Kind.STRING -> "kotlin.String"
            Kind.INT -> "kotlin.Int"
            Kind.LONG -> "kotlin.Long"
            Kind.DOUBLE -> "kotlin.Double"
            Kind.BOOLEAN -> "kotlin.Boolean"
            Kind.ID -> "java.util.UUID"
            Kind.INSTANT -> "java.time.Instant"
            Kind.DURATION -> "java.time.Duration"
            else -> fqn
        }

    /** The Kotlin type of the property. */
    val kotlin: String get() = (if (list) "kotlin.collections.List<$kotlinElement>" else kotlinElement) + if (nullable) "?" else ""
}

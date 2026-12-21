package ru.spliterash.core.graphql.api

/** The generated description of one \`@Api\` entity; a Spring bean, found by type. */
abstract class ApiDescriptor<E : Any>(
    val entityClass: Class<E>,
    val name: String,
    val plural: String,
    val table: String,
    val fields: List<ApiField<E>>,
    /** The ids inside the JSON columns of an entity, generated when the entity has any. */
    private val referencesOf: ((E) -> List<ReferenceUse>)? = null,
) {
    /** The ids this entity holds inside its JSON columns. */
    fun references(entity: E): List<ReferenceUse> = referencesOf?.invoke(entity).orEmpty()

    /** The field named [name]. */
    fun field(name: String): ApiField<E> = fields.firstOrNull { it.name == name } ?: error("$this.name has no field $name")

    override fun toString(): String = name
}

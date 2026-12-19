package ru.spliterash.core.graphql.api

import ru.spliterash.core.annotations.Violation
import java.util.UUID

/** How a value is shown in the API. */
enum class ApiKind { STRING, INT, LONG, DOUBLE, BOOLEAN, ID, INSTANT, DURATION, ENUM, ENTITY, OBJECT, POLY }

/**
 * A property of an entity or JSON class as the runtime needs it. [read] is a generated reader, so no reflection is involved;
 * [typeName] is the GraphQL name of an enum, entity or JSON type, or of the scalar.
 */
class ApiField<E : Any>(
    val name: String,
    val kind: ApiKind,
    val typeName: String,
    val nullable: Boolean,
    val list: Boolean,
    val input: Boolean,
    /** Marked `@Restricted`: read and written only with the field permissions. */
    val restricted: Boolean,
    val read: (E) -> Any?,
)

/** A reference an input carries: the caller must be able to read the [target] it points to. */
class InputRef(val target: String, val id: UUID, val path: List<String>)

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

/** The generated description of a data class (or of one subtype of a sealed class) stored in a JSON column. */
abstract class JsonDescriptor<T : Any>(val type: Class<T>, val name: String, val fields: List<ApiField<T>>)

/** An element of a bulk operation. */
data class BulkItemRef(val id: UUID, val expectedVersion: Int)

/** The generated mutations of one entity. The entry points of the error analysis are the methods of the implementing class. */
interface CrudOperations<E : Any> {
    val descriptor: ApiDescriptor<E>

    fun create(args: Map<String, Any?>): Any = throw UnsupportedOperationException("create is not enabled for ${descriptor.name}")

    fun update(id: UUID, expectedVersion: Int, args: Map<String, Any?>): Any = throw UnsupportedOperationException("update is not enabled for ${descriptor.name}")

    fun delete(id: UUID, expectedVersion: Int): Any = throw UnsupportedOperationException("delete is not enabled for ${descriptor.name}")

    fun bulkUpdate(items: List<BulkItemRef>, args: Map<String, Any?>): Any = throw UnsupportedOperationException("bulk update is not enabled for ${descriptor.name}")
}

/** A custom operation of an entity or a global one, generated from an \`@Action\` function: the runtime calls it by [field]. */
abstract class ActionOperation(val field: String, val entity: String?, val transactional: Boolean = true) {
    /** Runs the action; \`id\` is null for a global action. */
    abstract fun invoke(id: UUID?, expectedVersion: Int?, args: Map<String, Any?>): Any
}

/** A connection with its own loading (\`@Connection\` in \`Connections<Parent>\`). */
class CustomConnection(val parent: String, val name: String, val child: String, val load: (List<Any>) -> Map<UUID, List<Any>>)

/** What \`deleteX\` returns on success. */
class DeletedResult(val id: UUID)

/** A scalar result of an action or a custom mutation, shown as \`<Scalar>Value\`. */
class ScalarValue(val type: String, val value: Any?)

/** Collects the violations of one operation. */
class Violations {
    private val items = ArrayList<Violation>()

    val size: Int get() = items.size
    val isEmpty: Boolean get() = items.isEmpty()

    fun add(path: List<String>, code: String, message: String) {
        items += Violation(path, code, message)
    }

    fun addAll(violations: Collection<Violation>) {
        items += violations
    }

    fun toList(): List<Violation> = items.toList()
}

/** One id found in a JSON value of an entity, with where it was found. */
class ReferenceUse(val target: String, val id: UUID, val path: List<String>, val acyclic: Boolean)


/** The generated description of the root of a sealed JSON hierarchy: which GraphQL type a stored value is. */
abstract class PolyDescriptor<T : Any>(val root: Class<T>, val name: String, val subtypes: Map<Class<out T>, String>)

/** What \`bulkUpdateX\` returns on success: the changed records. */
class BulkResult(val type: String, val items: List<Any>)

/** The id of a reference without loading it: a Hibernate proxy knows its id. */
object ProxyIds {
    fun idOf(entity: Any?): UUID? = when (entity) {
        null -> null
        is org.hibernate.proxy.HibernateProxy -> entity.hibernateLazyInitializer.identifier as UUID
        is ru.spliterash.core.data.entity.BaseEntity -> entity.id
        else -> error("not an entity: $entity")
    }
}

/** The operations generated from the `@Action` functions of one class. */
interface ActionProvider {
    val operations: List<ActionOperation>
}

/** The custom connections generated from one `Connections` class. */
interface CustomConnectionProvider {
    val connections: List<CustomConnection>
}

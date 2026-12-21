package ru.spliterash.core.graphql.api

import java.util.UUID

/** The generated mutations of one entity. The entry points of the error analysis are the methods of the implementing class. */
interface CrudOperations<E : Any> {
    val descriptor: ApiDescriptor<E>

    fun create(args: Map<String, Any?>): Any = throw UnsupportedOperationException("create is not enabled for ${descriptor.name}")

    fun update(id: UUID, expectedVersion: Int?, args: Map<String, Any?>): Any = throw UnsupportedOperationException("update is not enabled for ${descriptor.name}")

    fun delete(id: UUID, expectedVersion: Int?, args: Map<String, Any?> = emptyMap()): Any = throw UnsupportedOperationException("delete is not enabled for ${descriptor.name}")

    fun bulkUpdate(items: List<BulkItemRef>, args: Map<String, Any?>): Any = throw UnsupportedOperationException("bulk update is not enabled for ${descriptor.name}")
}

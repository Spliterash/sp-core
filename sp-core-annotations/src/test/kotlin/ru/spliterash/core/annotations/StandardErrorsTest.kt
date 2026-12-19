package ru.spliterash.core.annotations

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.UUID

class StandardErrorsTest {
    private val id = UUID.fromString("018f0000-0000-7000-8000-000000000001")

    @Test
    fun `standard errors are common errors with stable codes`() {
        assertEquals("VERSION_CONFLICT", VersionConflictException("Product", id, 4).code)
        assertEquals("HAS_REFERENCES", HasReferencesException("Product", id, listOf(BlockingReference("Order", id, "product"))).code)
        assertEquals("NOT_FOUND", NotFoundException("Product", id).code)
        assertEquals("ILLEGAL_TRANSITION", IllegalTransitionException("pay", "NEW").code)
        assertEquals("BULK_FAILED", BulkFailedException(emptyList()).code)
        assertEquals("VALIDATION_FAILED", ValidationFailedException(listOf(Violation("title", "blank"))).code)
    }

    @Test
    fun `messages name the record`() {
        assertEquals("Product $id was changed concurrently, current version is 4", VersionConflictException("Product", id, 4).message)
    }

    @Test
    fun `an api error has no stack trace`() {
        assertEquals(0, NotFoundException("Product", id).stackTrace.size)
        assertEquals(listOf("rewards", "2", "amount"), Violation(listOf("rewards", "2", "amount"), "min", "m").path)
    }

    @Test
    fun `has references groups the blocking records per type and field`() {
        val e = HasReferencesException("Cat", id, listOf(BlockingReference("Product", id, "category"), BlockingReference("Product", UUID.randomUUID(), "category")))
        assertEquals(listOf(ReferenceGroup("Product", "category", 2, e.references.map { it.id })), e.groups)
    }
}

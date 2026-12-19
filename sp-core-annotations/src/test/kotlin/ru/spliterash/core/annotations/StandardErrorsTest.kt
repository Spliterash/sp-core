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
        assertEquals("VALIDATION_FAILED", ValidationFailedException(listOf(Violation("title", "blank"))).code)
    }

    @Test
    fun `messages name the record`() {
        assertEquals("Product $id was changed concurrently, current version is 4", VersionConflictException("Product", id, 4).message)
    }
}

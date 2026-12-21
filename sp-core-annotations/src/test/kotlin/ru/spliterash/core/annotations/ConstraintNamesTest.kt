package ru.spliterash.core.annotations

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ConstraintNamesTest {
    @Test
    fun `names are snake case with a prefix`() {
        assertEquals("fk_catalog_product_category_id", ConstraintNames.foreignKey("CatalogProduct", listOf("categoryId")))
        assertEquals("uq_parcel_region_code", ConstraintNames.uniqueKey("parcel", listOf("region", "code")))
        assertEquals("idx_parcel_label", ConstraintNames.index("parcel", listOf("label")))
        assertEquals("parcel_region_code_key", ConstraintNames.inlineUnique("parcel", listOf("region", "code")))
    }

    @Test
    fun `a long name is cut to 63 characters with a stable hash and two long names differ`() {
        val table = "a".repeat(40)
        val a = ConstraintNames.foreignKey(table, listOf("b".repeat(30) + "x"))
        val b = ConstraintNames.foreignKey(table, listOf("b".repeat(30) + "y"))
        assertEquals(63, a.length)
        assertTrue(a != b)
        assertEquals(a, ConstraintNames.foreignKey(table, listOf("b".repeat(30) + "x")))
        assertEquals(63, ConstraintNames.inlineUnique(table, listOf("c".repeat(40))).length)
    }
}

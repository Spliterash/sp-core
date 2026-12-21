@file:OptIn(org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi::class)

package ru.spliterash.core.ksp

import com.tschuchort.compiletesting.KotlinCompilation.ExitCode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Nothing needs a name: the catalog gets the names that Hibernate (with the naming strategy of sp-core) and PostgreSQL give. */
class ImplicitConstraintNamesTest {
    private val source = """
        package x
        import jakarta.persistence.*
        import ru.spliterash.core.annotations.*
        import ru.spliterash.core.data.entity.BaseEntity

        @Entity @Api
        class Box : BaseEntity() { @Input lateinit var label: String }

        @Entity @Api
        @Table(uniqueConstraints = [UniqueConstraint(columnNames = ["region", "code"])], indexes = [Index(columnList = "region, label", unique = true)])
        class Item : BaseEntity() {
            @Input lateinit var region: String
            @Input lateinit var code: String
            @Input lateinit var label: String
            @Input @Column(unique = true) lateinit var barcode: String
            @ManyToOne(fetch = FetchType.LAZY, optional = false) lateinit var box: Box
            @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "spare_box_id", unique = true) var spare: Box? = null
            @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(foreignKey = ForeignKey(name = "fk_item_alt")) var alt: Box? = null
        }
    """.trimIndent()

    @Test
    fun `unnamed constraints, unique columns and foreign keys are registered under the deterministic names`() {
        val run = runKsp(source)
        assertEquals(ExitCode.OK, run.result.exitCode, run.result.messages)
        val index = String(run.resources.getValue(run.resources.keys.first { it.endsWith("test.json") }))
        for (name in listOf("item_region_code_key", "item_region_label_key", "item_barcode_key", "item_spare_box_id_key", "fk_item_box_id", "fk_item_alt", "fk_item_spare_box_id")) {
            assertTrue("\"$name\"" in index, "$name is not in: $index")
        }
    }
}

@file:OptIn(org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi::class)

package ru.spliterash.core.ksp

import com.tschuchort.compiletesting.KotlinCompilation.ExitCode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Metas: the field of the holder, the mutations only on request, and the rules that fail the build. */
class MetaModelTest {
    private val head = """
        package x
        import jakarta.persistence.*
        import org.hibernate.envers.Audited
        import ru.spliterash.core.annotations.*
        import ru.spliterash.core.data.entity.BaseEntity
        import ru.spliterash.core.meta.MetaEntity
    """.trimIndent()

    private fun holder(audited: Boolean = false, mutations: String = "ApiMutation.CREATE, ApiMutation.UPDATE") = """
        @Entity ${if (audited) "@Audited" else ""}
        @Api(mutations = [$mutations])
        class Item : BaseEntity() { @Input lateinit var title: String }
    """

    private fun meta(name: String, audited: Boolean = false, options: String = "mutations = true", unique: Boolean = true, holder: String = "Item") = """
        @Entity ${if (audited) "@Audited" else ""}
        @Meta(holder = $holder::class, $options)
        class $name : MetaEntity<$holder>() {
            @ManyToOne(fetch = FetchType.LAZY, optional = false)
            @JoinColumn(${if (unique) "unique = true, " else ""}foreignKey = ForeignKey(name = "fk_${name.lowercase()}"))
            override lateinit var holder: $holder
            @Input var damage: Int = 0
        }
    """

    private fun run(vararg parts: String) = runKsp(head + "\n" + parts.joinToString("\n"))

    @Test
    fun `a meta gets the field of its holder, attach update and detach on request, and no CRUD`() {
        val run = run(holder(), meta("ItemWeaponMeta"), meta("ItemExpireMeta", options = "mutations = false"))
        assertEquals(ExitCode.OK, run.result.exitCode, run.result.messages)
        val index = String(run.resources.getValue("META-INF/sp-core/index/test.json".let { k -> run.resources.keys.first { it.endsWith("test.json") } }))
        assertTrue("\"field\":\"weaponMeta\"" in index, index)
        assertTrue("\"field\":\"expireMeta\"" in index, index)
        assertTrue("\"field\":\"attachItemWeaponMeta\"" in index && "\"method\":\"detach\"" in index, index)
        assertFalse("attachItemExpireMeta" in index, index)
        assertFalse("createItemWeaponMeta" in index, index)
        assertTrue("ItemWeaponMetaMetaMutations.kt" in run.generatedSources().keys || run.generatedSources().keys.any { it.startsWith("ItemWeaponMeta") && it.endsWith("MetaMutations.kt") }, run.generatedSources().keys.toString())
        assertFalse(run.generatedSources().keys.any { it.startsWith("ItemExpireMeta") && it.endsWith("MetaMutations.kt") })
        // The closed meta keeps its grant on the holder, the permissions of the meta itself do not exist.
        assertFalse("\"key\":\"ItemWeaponMeta.read\"" in index, index)
    }

    @Test
    fun `a closed meta adds fields read to the permissions of the holder`() {
        val run = run(holder(), meta("ItemSecretMeta", options = "restricted = true"))
        assertEquals(ExitCode.OK, run.result.exitCode, run.result.messages)
        val index = String(run.resources.entries.first { it.key.endsWith("test.json") }.value)
        assertTrue("\"key\":\"Item.fields.secretMeta.read\"" in index, index)
    }

    @Test
    fun `two metas with the same field name fail the build with both classes`() {
        val clash = run(holder(), meta("ItemWeaponMeta"), meta("WeaponMeta"))
        assertEquals(ExitCode.COMPILATION_ERROR, clash.result.exitCode)
        assertTrue("x.ItemWeaponMeta" in clash.result.messages && "x.WeaponMeta" in clash.result.messages && "'weaponMeta'" in clash.result.messages, clash.result.messages)
    }

    @Test
    fun `a holder that is not an API entity fails the build`() {
        val plain = "@Entity class Plain : BaseEntity()"
        val run = run(plain, meta("PlainThingMeta", holder = "Plain"))
        assertEquals(ExitCode.COMPILATION_ERROR, run.result.exitCode)
        assertTrue("must be an @Api entity" in run.result.messages, run.result.messages)
    }

    @Test
    fun `a meta that is not audited under an audited holder fails the build with its class`() {
        val run = run(holder(audited = true), meta("ItemWeaponMeta"))
        assertEquals(ExitCode.COMPILATION_ERROR, run.result.exitCode)
        assertTrue("x.ItemWeaponMeta" in run.result.messages && "@Audited" in run.result.messages, run.result.messages)
        assertEquals(ExitCode.OK, run(holder(audited = true), meta("ItemWeaponMeta", audited = true)).result.exitCode)
    }

    @Test
    fun `the holder column must be unique and meta mutations need the update of the holder`() {
        val notUnique = run(holder(), meta("ItemWeaponMeta", unique = false))
        assertEquals(ExitCode.COMPILATION_ERROR, notUnique.result.exitCode)
        assertTrue("unique = true" in notUnique.result.messages, notUnique.result.messages)
        val readOnlyHolder = run(holder(mutations = "ApiMutation.CREATE"), meta("ItemWeaponMeta"))
        assertEquals(ExitCode.COMPILATION_ERROR, readOnlyHolder.result.exitCode)
        assertTrue("needs ApiMutation.UPDATE" in readOnlyHolder.result.messages, readOnlyHolder.result.messages)
    }
}

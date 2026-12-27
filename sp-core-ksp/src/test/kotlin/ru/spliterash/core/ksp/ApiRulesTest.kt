@file:OptIn(org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi::class)

package ru.spliterash.core.ksp

import com.tschuchort.compiletesting.KotlinCompilation.ExitCode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The rules of the API model: every violation fails the compilation of the module and names the declaration. */
class ApiRulesTest {
    private fun entity(body: String, extraImports: String = "") = """
        package x
        import jakarta.persistence.*
        import ru.spliterash.core.annotations.*
        import ru.spliterash.core.data.entity.BaseEntity
        $extraImports

        @Entity
        @Api(mutations = [ApiMutation.CREATE])
        class Thing : BaseEntity() {
            @Input lateinit var title: String
            $body
        }
    """.trimIndent()

    private fun fails(source: String, vararg mentions: String) {
        val run = runKsp(source)
        assertEquals(ExitCode.COMPILATION_ERROR, run.result.exitCode, run.result.messages)
        for (m in mentions) assertTrue(m in run.result.messages, "'$m' is not in: ${run.result.messages}")
    }

    @Test
    fun `a typed path of a wrong type does not compile`() {
        val ok = entity("@Input var price: Int = 0") + "\nval p: ApiPath<Thing, Int> = ThingPaths.price\nval q: ApiPath<Thing, String> = ThingPaths.title\n"
        val good = runKsp(ok)
        assertEquals(ExitCode.OK, good.result.exitCode, good.result.messages)
        val bad = runKsp(entity("@Input var price: Int = 0") + "\nval p: ApiPath<Thing, String> = ThingPaths.price\n")
        assertEquals(ExitCode.COMPILATION_ERROR, bad.result.exitCode, bad.result.messages)
        assertTrue("Type mismatch" in bad.result.messages || "mismatch" in bad.result.messages, bad.result.messages)
    }

    @Test
    fun `a path through a reference has the type of the target property`() {
        val source = """
            package x
            import jakarta.persistence.*
            import ru.spliterash.core.annotations.*
            import ru.spliterash.core.data.entity.BaseEntity

            @Entity @Api class Box : BaseEntity() { @Input lateinit var label: String }

            @Entity @Api
            class Item : BaseEntity() {
                @ManyToOne(fetch = FetchType.LAZY, optional = false)
                @JoinColumn(foreignKey = ForeignKey(name = "fk_item_box"))
                lateinit var box: Box
            }

            val ok: ApiPath<Item, String> = ItemPaths.box.label
            val wrong: ApiPath<Item, Int> = ItemPaths.box.label
        """.trimIndent()
        val run = runKsp(source)
        assertEquals(ExitCode.COMPILATION_ERROR, run.result.exitCode, run.result.messages)
        assertTrue("wrong" in run.result.messages || "mismatch" in run.result.messages, run.result.messages)
    }

    @Test
    fun `Hidden and Input together are rejected`() = fails(entity("@Hidden @Input var secret: String = \"\""), "Thing.secret", "@Hidden and @Input")

    @Test
    fun `Input on a property without a backing field is rejected`() =
        fails(entity("@Input val upper: String get() = title.uppercase()"), "Thing.upper", "not persistent")

    @Test
    fun `Input on a Transient property is rejected`() = fails(entity("@Input @Transient var cache: String = \"\""), "Thing.cache", "not persistent")

    @Test
    fun `Filterable belongs on a JSON list of plain values`() {
        fails(entity("@Filterable var other: String = \"\""), "Thing.other", "@Filterable belongs on a list")
        fails(entity("@Filterable var boxes: List<Box> = emptyList()") + "\ndata class Box(val at: java.time.Instant)", "Thing.boxes", "@Filterable belongs on a list")
    }

    @Test
    fun `Connection outside a ManyToOne is rejected`() =
        fails(entity("@Connection(\"things\") @Input var other: String = \"\""), "Thing.other", "@Connection belongs on a @ManyToOne property")

    @Test
    fun `Connection on a ManyToOne of an Api entity is accepted`() {
        val source = """
            package x
            import jakarta.persistence.*
            import ru.spliterash.core.annotations.*
            import ru.spliterash.core.data.entity.BaseEntity

            @Entity @Api class Box : BaseEntity() { @Input lateinit var label: String }

            @Entity @Api
            class Item : BaseEntity() {
                @Connection("items") @ManyToOne(fetch = FetchType.LAZY, optional = false)
                @JoinColumn(foreignKey = ForeignKey(name = "fk_item_box"))
                lateinit var box: Box
            }
        """.trimIndent()
        val run = runKsp(source)
        assertEquals(ExitCode.OK, run.result.exitCode, run.result.messages)
    }

    @Test
    fun `an Action parameter that GraphQL cannot express is rejected`() {
        val source = entity("") + """

            class ThingActions : EntityActions<Thing> {
                @Action fun upload(thing: Thing, file: java.io.File): Thing = thing
            }
        """.trimIndent()
        fails(source, "ThingActions.upload", "file")
    }

    @Test
    fun `an Action parameter that is a data class is accepted`() {
        val source = entity("") + """

            data class Box(val a: Int)
            class ThingActions : EntityActions<Thing> {
                @Action fun put(thing: Thing, box: Box): Thing = thing
            }
        """.trimIndent()
        val run = runKsp(source)
        assertEquals(ExitCode.OK, run.result.exitCode, run.result.messages)
    }

    @Test
    fun `an Action parameter that is an entity is rejected`() {
        val source = entity("") + """

            class ThingActions : EntityActions<Thing> {
                @Action fun put(thing: Thing, other: Thing): Thing = thing
            }
        """.trimIndent()
        fails(source, "ThingActions.put", "other")
    }

    @Test
    fun `an Action with scalar and enum parameters is accepted`() {
        val source = entity("") + """

            enum class Mode { FAST, SLOW }
            class ThingActions : EntityActions<Thing> {
                @Action fun run(thing: Thing, times: Int, mode: Mode, tags: List<String>): Thing = thing
            }
        """.trimIndent()
        val run = runKsp(source)
        assertEquals(ExitCode.OK, run.result.exitCode, run.result.messages)
    }

    @Test
    fun `RESTORE needs a history and something to restore`() {
        fun thing(audited: String, mutations: String) = entity("").replace("@Api(mutations = [ApiMutation.CREATE])", "$audited @Api(mutations = [$mutations])")
        fails(thing("", "ApiMutation.UPDATE, ApiMutation.RESTORE"), "Thing", "@Audited")
        fails(thing("@org.hibernate.envers.Audited", "ApiMutation.RESTORE"), "Thing", "UPDATE or CREATE")
    }
}

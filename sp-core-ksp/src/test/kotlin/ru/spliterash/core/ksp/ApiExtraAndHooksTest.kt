@file:OptIn(org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi::class)

package ru.spliterash.core.ksp

import com.tschuchort.compiletesting.KotlinCompilation.ExitCode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ApiExtraAndHooksTest {
    private val header = """
        package x
        import jakarta.persistence.*
        import jakarta.persistence.criteria.*
        import ru.spliterash.core.annotations.*
        import ru.spliterash.core.data.entity.BaseEntity
        import ru.spliterash.core.security.policy.SecurityPredicate
        import ru.spliterash.core.security.principal.SecurityPrincipal
        import java.time.Instant
        import java.util.UUID
    """.trimIndent()

    private val baseEntity = """
        @Entity
        @Api(mutations = [ApiMutation.CREATE, ApiMutation.UPDATE, ApiMutation.DELETE], bulk = true)
        class Item : BaseEntity() {
            @Input lateinit var name: String
            @Input var price: Int = 0
        }
    """.trimIndent()

    @Test
    fun `extras on create, update and delete compile with typed hooks and security predicate`() {
        val run = runKsp(
            """
            $header
            $baseEntity

            @ApiExtra(Item::class, mutations = [ApiMutation.CREATE, ApiMutation.UPDATE])
            data class ItemWriteExtra(
                val notify: Boolean = false,
                val note: String? = null,
                @Restricted(Restrict.WRITE)
                val forceSync: Boolean = false,
                @EntityReference(Item::class)
                val relatedId: UUID? = null,
            )

            @ApiExtra(Item::class, mutations = [ApiMutation.DELETE])
            data class ItemDeleteExtra(
                val reason: String,
            )

            class ItemLifecycleHooks :
                CreateHooks<Item, CreateItemInput>,
                UpdateHooks<Item, ItemSnapshot, UpdateItemInput>,
                DeleteHooks<Item, DeleteItemInput> {
                override fun beforeApplyCreate(entity: Item, input: CreateItemInput) { input.extra.notify }
                override fun beforeLoadUpdate(id: UUID, input: UpdateItemInput) { input.extra.forceSync }
                override fun beforeUpdate(entity: Item, before: ItemSnapshot, input: UpdateItemInput) {
                    if (input.price is Patch.Set) entity.price = input.price.value
                }
                override fun afterUpdate(entity: Item, before: ItemSnapshot, input: UpdateItemInput) { input.extra.note }
                override fun beforeDelete(entity: Item, input: DeleteItemInput) { input.extra.reason }
            }

            @ApiSecurityPredicate(Item::class, "cheap")
            class CheapItemPredicate : SecurityPredicate<Item> {
                override fun toPredicate(root: From<*, *>, query: AbstractQuery<*>, cb: CriteriaBuilder, principal: SecurityPrincipal, now: Instant): Predicate =
                    cb.lessThan(root.get("price"), 100)
                override fun matches(entity: Item, principal: SecurityPrincipal, now: Instant): Boolean = entity.price < 100
            }
            """.trimIndent(),
        )
        assertEquals(ExitCode.OK, run.result.exitCode, run.result.messages)
        val index = String(run.resources.entries.first { it.key.startsWith("META-INF/sp-core/index/") }.value)
        assertTrue("\"extras\"" in index && "\"forceSync\"" in index && "\"reason\"" in index, index)
        assertTrue("\"Item.fields.forceSync.write\"" in index, index)
        assertTrue("\"securityPredicates\":[{\"entity\":\"Item\",\"name\":\"cheap\",\"class\":\"x.CheapItemPredicate\"}]" in index, index)
        val generated = run.generatedSources()
        assertTrue(generated.keys.any { it.endsWith("CheapItemPredicateRegistration.kt") }, generated.keys.toString())
    }

    @Test
    fun `invalid @ApiExtra declarations fail compilation`() {
        val disabledMutation = runKsp(
            """
            $header
            @Entity @Api(mutations = [ApiMutation.CREATE]) class OnlyCreate : BaseEntity() { @Input lateinit var name: String }
            @ApiExtra(OnlyCreate::class, mutations = [ApiMutation.UPDATE]) data class BadExtra(val flag: Boolean = false)
            """.trimIndent(),
        )
        assertEquals(ExitCode.COMPILATION_ERROR, disabledMutation.result.exitCode)
        assertTrue("does not enable ApiMutation.UPDATE" in disabledMutation.result.messages, disabledMutation.result.messages)

        val fieldCollision = runKsp(
            """
            $header
            $baseEntity
            @ApiExtra(Item::class, mutations = [ApiMutation.UPDATE]) data class BadExtra(val name: String? = null)
            """.trimIndent(),
        )
        assertEquals(ExitCode.COMPILATION_ERROR, fieldCollision.result.exitCode)
        assertTrue("collides with existing field 'name'" in fieldCollision.result.messages, fieldCollision.result.messages)

        val deleteReserved = runKsp(
            """
            $header
            $baseEntity
            @ApiExtra(Item::class, mutations = [ApiMutation.DELETE]) data class BadDel(val id: String)
            """.trimIndent(),
        )
        assertEquals(ExitCode.COMPILATION_ERROR, deleteReserved.result.exitCode)
        assertTrue("collides with existing field 'id'" in deleteReserved.result.messages, deleteReserved.result.messages)
    }

    @Test
    fun `invalid @ApiSecurityPredicate declarations fail compilation`() {
        val fieldCollision = runKsp(
            """
            $header
            $baseEntity
            @ApiSecurityPredicate(Item::class, "price")
            class Colliding : SecurityPredicate<Item> {
                override fun toPredicate(root: From<*, *>, query: AbstractQuery<*>, cb: CriteriaBuilder, principal: SecurityPrincipal, now: Instant): Predicate = cb.conjunction()
                override fun matches(entity: Item, principal: SecurityPrincipal, now: Instant): Boolean = true
            }
            """.trimIndent(),
        )
        assertEquals(ExitCode.COMPILATION_ERROR, fieldCollision.result.exitCode)
        assertTrue("collides with field 'Item.price'" in fieldCollision.result.messages, fieldCollision.result.messages)

        val wrongInterface = runKsp(
            """
            $header
            $baseEntity
            @ApiSecurityPredicate(Item::class, "cheap")
            class NotAPredicate
            """.trimIndent(),
        )
        assertEquals(ExitCode.COMPILATION_ERROR, wrongInterface.result.exitCode)
        assertTrue("must implement SecurityPredicate<Item>" in wrongInterface.result.messages, wrongInterface.result.messages)
    }
}

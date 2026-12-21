@file:OptIn(org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi::class)

package ru.spliterash.core.ksp

import com.tschuchort.compiletesting.KotlinCompilation.ExitCode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PermissionCatalogTest {
    private fun entity(name: String, className: String, mutations: String, body: String = "", annotations: String = "") = """
        @Entity
        $annotations
        @Api(name = "$name", mutations = [$mutations])
        class $className : BaseEntity() {
            @Input lateinit var title: String
            $body
        }
    """

    private fun source(vararg parts: String) = """
        package x
        import jakarta.persistence.*
        import org.hibernate.envers.Audited
        import ru.spliterash.core.annotations.*
        import ru.spliterash.core.data.entity.BaseEntity
    """.trimIndent() + "\n" + parts.joinToString("\n")

    private fun keys(src: String): List<String> {
        val run = runKsp(src)
        assertEquals(ExitCode.OK, run.result.exitCode, run.result.messages)
        val index = String(run.resources.entries.first { it.key.startsWith("META-INF/sp-core/index/") }.value)
        return Regex("\"key\":\"([^\"]+)\"").findAll(index.substringAfter("\"permissions\"")).map { it.groupValues[1] }.toList()
    }

    @Test
    fun `the catalog uses the GraphQL name, and only the operations the entity has`() {
        val keys = keys(source(entity("Foo", "FooEntity", "ApiMutation.CREATE")))
        assertTrue("Foo.read" in keys && "Foo.list" in keys && "Foo.create" in keys, keys.toString())
        assertFalse(keys.any { it.startsWith("FooEntity") }, keys.toString())
        assertFalse("Foo.delete" in keys || "Foo.update" in keys, keys.toString())
    }

    @Test
    fun `history exists only for an audited entity`() {
        assertFalse("Foo.history" in keys(source(entity("Foo", "FooEntity", "ApiMutation.CREATE"))))
        assertTrue("Foo.history" in keys(source(entity("Foo", "FooEntity", "ApiMutation.CREATE", annotations = "@Audited"))))
    }

    @Test
    fun `restricted relations, subscribe, actions and global actions get their keys`() {
        val keys = keys(source(
            entity("Foo", "FooEntity", "ApiMutation.CREATE"),
            "@Entity @Api(name = \"Bar\", mutations = [ApiMutation.CREATE]) class BarEntity : BaseEntity() { @Input @Connection(\"bars\", restricted = true) @ManyToOne @JoinColumn(foreignKey = ForeignKey(name = \"fk_bar_foo\")) lateinit var foo: FooEntity }",
            "@Entity @Api(name = \"Baz\", mutations = [ApiMutation.CREATE]) class BazEntity : BaseEntity() { @Input @Connection(\"bazes\") @ManyToOne @JoinColumn(foreignKey = ForeignKey(name = \"fk_baz_foo\")) lateinit var foo: FooEntity }",
            "@Entity @Api(name = \"Live\", subscribe = true) class LiveEntity : BaseEntity()",
            "class FooActions : EntityActions<FooEntity> { @Action fun claim(foo: FooEntity): FooEntity = foo }",
            "class Everything : GlobalActions { @Action fun launch(): Boolean = true }",
        ))
        assertTrue("Live.subscribe" in keys, keys.toString())
        assertFalse("Foo.subscribe" in keys, keys.toString())
        assertTrue("Foo.relations.bars" in keys, keys.toString())
        assertFalse("Foo.relations.bazes" in keys, keys.toString())
        assertTrue("Foo.actions.claim" in keys, keys.toString())
        assertTrue("global.launch" in keys, keys.toString())
    }

    @Test
    fun `a constant of another type does not compile in a check`() {
        val declarations = source(
            entity("Account", "AccountEntity", "ApiMutation.CREATE, ApiMutation.UPDATE"),
            entity("AccountBan", "AccountBanEntity", "ApiMutation.CREATE"),
            "fun <T : Any> check(permission: EntityPermission<T>, entity: T) {}",
        )
        val good = runKsp(declarations + "\nfun ok(a: AccountEntity) = check(AccountEntityPermissions.Update, a)\n")
        assertEquals(ExitCode.OK, good.result.exitCode, good.result.messages)
        val bad = runKsp(declarations + "\nfun bad(b: AccountBanEntity) = check(AccountEntityPermissions.Update, b)\n")
        assertEquals(ExitCode.COMPILATION_ERROR, bad.result.exitCode, bad.result.messages)
        val missing = runKsp(declarations + "\nfun gone(a: AccountEntity) = check(AccountEntityPermissions.Delete, a)\n")
        assertEquals(ExitCode.COMPILATION_ERROR, missing.result.exitCode, "an operation the entity does not have has no constant")
    }

    @Test
    fun `a closed field has a read permission, and a write one only when it is an input`() {
        val keys = keys(source(entity(
            "Foo", "FooEntity", "ApiMutation.CREATE",
            "@Input @Restricted var mail: String? = null\n @Restricted var log: String? = null\n @Input @Restricted(Restrict.WRITE) var prime: Boolean = false",
        )))
        assertTrue("Foo.fields.mail.read" in keys && "Foo.fields.mail.write" in keys, keys.toString())
        assertTrue("Foo.fields.log.read" in keys, keys.toString())
        assertFalse("Foo.fields.log.write" in keys, keys.toString())
        assertFalse("Foo.fields.prime.read" in keys, keys.toString())
        assertTrue("Foo.fields.prime.write" in keys, keys.toString())
        assertFalse("Foo.fields.title.read" in keys, "a public field has no permission")
    }

    @Test
    fun `an effective-nothing @Restricted annotation is rejected at compile time`() {
        val noInput = runKsp(source(entity("Foo", "FooEntity", "ApiMutation.UPDATE", "@Restricted(Restrict.WRITE) var prime: Boolean = false")))
        assertEquals(ExitCode.COMPILATION_ERROR, noInput.result.exitCode, noInput.result.messages)
    }

    @Test
    fun `named queries and subscriptions are in the catalog`() {
        val keys = keys(source(entity("Foo", "FooEntity", "ApiMutation.CREATE", annotations = "@ApiQuery(FooEntity::class, \"activeFoos\") @ApiSubscription(FooEntity::class, \"fooChanged\")")))
        assertTrue("Foo.queries.activeFoos" in keys && "Foo.subscriptions.fooChanged" in keys, keys.toString())
    }
}

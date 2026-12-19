package ru.spliterash.core.security.policy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import ru.spliterash.core.annotations.EntityPermission
import ru.spliterash.core.annotations.GlobalPermission
import ru.spliterash.core.security.principal.SecurityPrincipal
import java.time.Clock
import java.util.UUID

class PolicyModelTest {
    private val mapper = tools.jackson.databind.json.JsonMapper.builder().build()

    private fun policy(json: String) = CompiledPolicy.fromJson(mapper.readTree(json))

    private val active = """{"t":"cmp","op":"==","left":{"k":"path","segments":["active"],"owners":["Foo"],"type":"BOOLEAN"},"right":{"k":"lit","type":"BOOLEAN","value":true}}"""
    private val mine = """{"t":"cmp","op":"==","left":{"k":"path","segments":["owner","id"],"owners":["Foo","Foo"],"type":"ID"},"right":{"k":"var","name":"currentAccountId"}}"""

    private val compiled = policy(
        """{"catalogHash":"h","roles":[
          {"name":"anonymous","extends":[],"grants":[{"key":"Foo.read","conditions":[$active]}]},
          {"name":"user","extends":["anonymous"],"grants":[{"key":"Foo.read","conditions":[$mine]},{"key":"Foo.update","conditions":[$mine]}]},
          {"name":"moderator","extends":["user"],"grants":[{"key":"Foo.read"},{"key":"Foo.delete"}]},
          {"name":"other","extends":[],"grants":[{"key":"Foo.create"}]}
        ]}""",
    )

    private fun merged(vararg roles: String) = compiled.merge(setOf("anonymous") + roles)

    @Test
    fun `conditions of several roles are joined with or`() {
        val read = merged("user")["Foo.read"] as Access.Conditional
        assertEquals(2, read.conditions.size)
    }

    @Test
    fun `an unconditional grant absorbs the conditional ones`() {
        assertEquals(Access.Unconditional, merged("user", "moderator")["Foo.read"])
        assertEquals(Access.Unconditional, merged("moderator")["Foo.delete"])
    }

    @Test
    fun `extends is followed, unknown roles are ignored and a role not asked for gives nothing`() {
        val m = merged("moderator", "no-such-role")
        assertTrue(m.containsKey("Foo.update"))
        assertFalse(m.containsKey("Foo.create"))
        assertEquals(setOf("anonymous", "user", "moderator"), compiled.closure(listOf("anonymous", "moderator", "no-such-role")))
    }

    @Test
    fun `the access of the caller follows the roles of the principal`() {
        val access = RolePolicyAccess(compiled, { error("not needed") }, Clock.systemUTC(), { SecurityPrincipal(UUID.randomUUID(), null, setOf("moderator")) })
        assertEquals(Access.Unconditional, access.grant(EntityPermission<Any>("Foo", "delete")))
        assertEquals(Access.None, access.grant(EntityPermission<Any>("Foo", "create")))
        assertFalse(access.isUnconditional(GlobalPermission("x")))
    }

    @Test
    fun `a manifest of another catalog is refused with a message about the stale manifest`() {
        val access = RolePolicyAccess(compiled, { error("not needed") }, Clock.systemUTC())
        val catalog = PermissionCatalog(listOf(EntityPermission<Any>("Foo", "read")))
        val e = assertThrows(IllegalStateException::class.java) { access.verify(catalog) }
        assertTrue(e.message!!.contains("stale"), e.message)
        val matching = RolePolicyAccess(CompiledPolicy(catalog.hash, emptyList()), { error("not needed") }, Clock.systemUTC())
        matching.verify(catalog)
    }

    @Test
    fun `the hash of the catalog does not depend on the order of the permissions`() {
        val a = PermissionCatalog(listOf(EntityPermission<Any>("A", "read"), GlobalPermission("x")))
        val b = PermissionCatalog(listOf(GlobalPermission("x"), EntityPermission<Any>("A", "read")))
        assertEquals(a.hash, b.hash)
        assertEquals(PermissionCatalog.hash(listOf("A.read", "global.x")), a.hash)
    }

    @Test
    fun `only the permissions of rows and states accept a condition`() {
        assertTrue(PermissionCatalog.isConditional("Foo.read"))
        assertTrue(PermissionCatalog.isConditional("Foo.fields.mail.read"))
        assertTrue(PermissionCatalog.isConditional("Foo.actions.claim"))
        assertFalse(PermissionCatalog.isConditional("Foo.list"))
        assertFalse(PermissionCatalog.isConditional("Foo.relations.items"))
        assertFalse(PermissionCatalog.isConditional("global.charge"))
        assertEquals("FIELDS_STAFF_REASON_READ", PermissionCatalog.enumValue("fields.staffReason.read"))
    }
}

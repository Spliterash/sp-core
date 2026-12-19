package ru.spliterash.core.test

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import ru.spliterash.core.security.policy.AccessPolicy.Access
import ru.spliterash.core.security.policy.AllowAll

class ConfigurablePolicyTest {
    @Test
    fun `allow-all allows everything and the configurable policy starts the same`() {
        for (policy in listOf(AllowAll, ConfigurablePolicy())) {
            assertEquals(Access.Unconditional, policy.read("Product"))
            assertTrue(policy.allows("Product", "update"))
            assertTrue(policy.allowsAction("Product.discount"))
        }
    }

    @Test
    fun `a test takes away exactly what it names and reset gives it back`() {
        val policy = ConfigurablePolicy()
        policy.deny("Product", "update")
        policy.denyAction("Product.discount")
        policy.read("Account", Access.None)
        assertFalse(policy.allows("Product", "update"))
        assertTrue(policy.allows("Product", "create"))
        assertFalse(policy.allowsAction("Product.discount"))
        assertEquals(Access.None, policy.read("Account"))
        policy.reset()
        assertTrue(policy.allows("Product", "update"))
        assertEquals(Access.Unconditional, policy.read("Account"))
    }
}

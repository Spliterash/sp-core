package ru.spliterash.core.gradle.roles

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import ru.spliterash.core.gradle.SpCoreVersion
import ru.spliterash.core.gradle.analysis.ApiModel
import ru.spliterash.core.gradle.analysis.Artifact
import ru.spliterash.core.gradle.analysis.Scope
import java.io.File

class RolePolicyBuilderTest {
    @TempDir
    lateinit var dir: File

    private val model: ApiModel = ApiModel.load(Scope(listOf(Artifact("fixture", emptyList(), emptyList(), listOf(INDEX.replace("@VERSION@", SpCoreVersion.VALUE))))))

    private fun roles(vararg files: Pair<String, String>): PolicyResult {
        File(dir, "roles").apply { mkdirs() }.also { d -> files.forEach { (n, t) -> File(d, n).writeText(t.trimIndent() + "\n") } }
        return RolePolicyBuilder.build(File(dir, "roles"), model)
    }

    @Suppress("UNCHECKED_CAST")
    private fun PolicyResult.grants(role: String): Map<String, Any?> =
        ((policy!!["roles"] as List<Map<String, Any?>>).first { it["name"] == role }["grants"] as List<Map<String, Any?>>).associate { it["key"] as String to it["conditions"] }

    private val valid = "anonymous.yml" to "role: anonymous\ngrants:\n  Account:\n    list: true\n    read: level >= 1\n"

    @Test
    fun `a correct role compiles and the policy has the catalog hash`() {
        val result = roles(valid, "mod.yml" to "role: mod\nextends: [anonymous]\ngrants:\n  Account:\n    read: true\n    fields:\n      mail:\n        read: id == \$currentAccountId\n")
        assertEquals(emptyList<String>(), result.errors)
        assertEquals(RolePolicyBuilder.catalog(model).hash, result.policy!!["catalogHash"])
        assertNull(result.grants("mod")["Account.read"])
        assertNotNull(result.grants("mod")["Account.fields.mail.read"])
        assertEquals(1, (result.grants("anonymous")["Account.read"] as List<*>).size)
    }

    @Test
    fun `the output does not depend on the order of the files, so a rebuild gives the same text`() {
        val a = roles(valid, "z.yml" to "role: z\ngrants:\n  Account:\n    list: true\n")
        val b = roles("z.yml" to "role: z\ngrants:\n  Account:\n    list: true\n", valid)
        assertEquals(RolePolicyBuilder.toJson(a.policy!!), RolePolicyBuilder.toJson(b.policy!!))
    }

    @Test
    fun `a duplicate key, a role that is not the file name and an unknown top-level key are reported with line and column`() {
        val result = roles(
            "moderator.yml" to "role: moder\ngrants:\n  Account:\n    list: true\n    list: true\n",
            "other.yml" to "role: other\nfoo: 1\n",
        )
        val text = result.errors.joinToString("\n")
        assertTrue("roles/moderator.yml:1:7: the role is 'moder' but the file is named 'moderator.yml'" in text, text)
        assertTrue("roles/moderator.yml:5:5: the key 'list' is given twice" in text, text)
        assertTrue("roles/other.yml:2:1: unknown key 'foo'" in text, text)
        assertNull(result.policy)
    }

    @Test
    fun `every kind of wrong grant is reported at once`() {
        val result = roles("bad.yml" to """
            role: bad
            extends: [ghost]
            grants:
              Nope:
                read: true
              Account:
                delete: true
                history: true
                list: level > 1
                read: false
                relations:
                  items: true
                fields:
                  nickname:
                    read: true
                  mail:
                    read: []
                    write: true
                  "*":
                    read: true
            global:
              launch: true
              scheduleOperation:
        """)
        val text = result.errors.joinToString("\n")
        for (part in listOf(
            "unknown type 'Nope'", "'Account' has no delete mutation", "'Account' is not audited", "'Account.list' accepts only 'true'",
            "'false' is not a grant", "an empty grant", "an empty list of conditions", "'Account' has no permission 'relations.items'",
            "the field 'nickname' of 'Account' is public", "the field is not an @Input of 'Account'", "the wildcard '*'", "unknown global action 'launch'",
            "the role 'ghost' in 'extends' does not exist",
        )) assertTrue(part in text, "$part\n$text")
        assertTrue(result.errors.all { Regex("^roles/bad\\.yml:\\d+:\\d+: ").containsMatchIn(it) }, text)
    }

    @Test
    fun `roles that extend each other are reported`() {
        val result = roles("a.yml" to "role: a\nextends: [b]\n", "b.yml" to "role: b\nextends: [a]\n")
        assertTrue(result.errors.any { "extend each other in a cycle" in it }, result.errors.toString())
    }

    @Test
    fun `a condition error points into the expression and names the permission`() {
        fun err(expr: String) = roles("c.yml" to "role: c\ngrants:\n  Account:\n    read: \"$expr\"\n").errors.joinToString("\n")
        val typo = err("acount.id == \$currentAccountId")
        assertTrue("roles/c.yml:4:" in typo && "has no field 'acount'" in typo && "Account.read" in typo, typo)
        assertTrue("collection" in err("tags == 'x'"), "collection")
        assertTrue("JSON" in err("meta.x == 'x'"), "json")
        assertTrue("unknown variable" in err("id == \$currentUser"), "variable")
        assertTrue("'ACTIV' is not a value of AccountState, the values are: ACTIVE, BANNED" in err("state == 'ACTIV'"), "enum")
        assertTrue("incompatible types" in err("id == 5"), "uuid vs number")
        assertTrue("incompatible types" in err("level == 'x'"), "number vs string")
        assertTrue("is a reference" in err("parent == 'x'"), "reference")
        assertTrue("is null" in err("level == null"), "null")
    }

    @Test
    fun `conditions of grants that need none and of fields in the right place compile to typed trees`() {
        val ok = roles("a.yml" to "role: a\ngrants:\n  Account:\n    read: [\"parent.id == \$currentAccountId\", \"state in ['ACTIVE'] and level >= 2 or not (nickname is null)\"]\n")
        assertEquals(emptyList<String>(), ok.errors)
        assertEquals(2, (ok.grants("a")["Account.read"] as List<*>).size)
    }

    @Test
    fun `write-only restricted field accepts write grants and rejects read grants`() {
        val ok = roles("admin.yml" to "role: admin\ngrants:\n  Account:\n    fields:\n      prime:\n        write: true\n")
        assertEquals(emptyList<String>(), ok.errors)
        assertTrue("Account.fields.prime.write" in ok.grants("admin"))

        val bad = roles("bad.yml" to "role: bad\ngrants:\n  Account:\n    fields:\n      prime:\n        read: true\n")
        assertTrue(bad.errors.any { "readable without a grant" in it }, bad.errors.toString())
    }

    @Test
    fun `custom security predicates and restricted extra fields compile and validate at build time`() {
        val ok = roles(
            "custom.yml" to """
                role: custom
                grants:
                  Account:
                    read: "active and not parent.active or level >= 5"
                    fields:
                      forceSync:
                        write: true
            """,
        )
        assertEquals(emptyList<String>(), ok.errors)
        assertTrue("Account.fields.forceSync.write" in ok.grants("custom"))

        val unknownPred = roles("bad1.yml" to "role: bad1\ngrants:\n  Account:\n    read: \"ghostPred\"\n")
        assertTrue(unknownPred.errors.any { "has no security predicate 'ghostPred'" in it }, unknownPred.errors.toString())

        val bareField = roles("bad2.yml" to "role: bad2\ngrants:\n  Account:\n    read: \"nickname\"\n")
        assertTrue(bareField.errors.any { "expected a comparison" in it }, bareField.errors.toString())

        val extraRead = roles("bad3.yml" to "role: bad3\ngrants:\n  Account:\n    fields:\n      forceSync:\n        read: true\n")
        assertTrue(extraRead.errors.any { "readable without a grant" in it }, extraRead.errors.toString())
    }

    @Test
    fun `a mutation without a permission and a subscription nobody declared are reported`() {
        val schema = "type Mutation {\n  createAccount: Account!\n  mystery: Account!\n}\ntype Subscription {\n  ticks: Account!\n}\n"
        val problems = PolicyChecks.rootFields(schema, model)
        assertTrue(problems.any { "Mutation.mystery has no permission" in it }, problems.toString())
        assertTrue(problems.any { "Mutation.createAccount" in it && "has no permission" in it }, problems.toString())
        assertTrue(problems.any { "Subscription.ticks has no permission" in it }, problems.toString())
    }

    companion object {
        private val INDEX = RolePolicyBuilderTest::class.java.getResource("/roles/index.json")!!.readText()
    }
}

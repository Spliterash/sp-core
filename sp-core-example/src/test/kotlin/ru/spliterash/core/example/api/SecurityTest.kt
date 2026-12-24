package ru.spliterash.core.example.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.UUID

/** The rows, relations, mutations, closed fields and permission queries of the example roles (resources/roles). */
class SecurityTest : ApiTest() {
    private fun id(a: Account) = a.id.toString()

    // ---- rows

    @Test
    fun `the own records are read through the connection of the account, which needs no id`() {
        val (me, user) = account("default")
        seed {
            val mine = newAccount("me", id = me)
            val other = newAccount("other")
            repeat(3) { newSetting(mine, "s$it") }
            repeat(2) { newSetting(other, "o$it") }
        }
        val first = user.execute("{ accountOwnSettings(first: 2, orderBy: [{ name: ASC }]) { totalCount nodes { name } pageInfo { endCursor hasNextPage } } }")
        assertThat(first.errors).isEmpty()
        assertThat(first.get("accountOwnSettings.totalCount")).isEqualTo(3)
        assertThat((0..1).map { first.get("accountOwnSettings.nodes.$it.name") }).containsExactly("s0", "s1")
        val cursor = first.get("accountOwnSettings.pageInfo.endCursor") as String
        val second = user.execute("{ accountOwnSettings(first: 2, after: \"$cursor\", orderBy: [{ name: ASC }]) { nodes { name } pageInfo { hasNextPage } } }")
        assertThat(second.get("accountOwnSettings.nodes.0.name")).isEqualTo("s2")
        assertThat(second.get("accountOwnSettings.pageInfo.hasNextPage")).isEqualTo(false)
        assertThat(user.execute("{ accountOwnSettings(accountId: \"$me\") { totalCount } }").get("accountOwnSettings.totalCount")).isEqualTo(3)
        assertThat(user.execute("{ account(id: \"$me\") { ownSettings { totalCount } } }").get("account.ownSettings.totalCount")).isEqualTo(3)
        assertThat(anonymous.execute("{ accountBanRecords { totalCount } }").classification).describedAs("nobody has no account").isEqualTo("UNAUTHORIZED")
    }

    @Test
    fun `a list is whole or refused, a filter that keeps to the readable records opens it`() {
        val (me, user) = account("default")
        val other = seed { newAccount("me", id = me).also { newBan(it, "mine"); newBan(it, "expired", active = false) }; newAccount("other").also { newBan(it, "foreign") } }
        fun bans(filter: String) = user.execute("{ accountBans(filter: $filter) { totalCount nodes { reason } } }")

        val refused = user.execute("{ accountBans { totalCount } }")
        assertThat(refused.classification).isEqualTo("FORBIDDEN")
        assertThat(refused.extension("permission")).isEqualTo("AccountBan.read")
        assertThat(refused.errors.single()["message"].toString()).contains("account.id", "active")
        val mine = "account: { id: { eq: \"$me\" } }"
        val open = bans("{ $mine, active: { eq: true } }")
        assertThat(open.errors).isEmpty()
        assertThat(open.get("accountBans.totalCount")).isEqualTo(1)
        assertThat(bans("{ and: [{ $mine }, { active: { eq: true } }], reason: { like: \"zzz\" } }").get("accountBans.totalCount")).isEqualTo(0)
        for (wide in listOf("{ $mine }", "{ or: [{ $mine, active: { eq: true } }, { reason: { eq: \"foreign\" } }] }", "{ not: { $mine, active: { eq: true } } }",
            "{ account: { id: { in: [\"$me\", \"${id(other)}\"] } }, active: { eq: true } }")) {
            assertThat(bans(wide).classification).describedAs(wide).isEqualTo("FORBIDDEN")
        }
        assertThat(user.execute("{ account(id: \"$me\") { banRecords { totalCount } } }").classification).describedAs("a relation follows the same rule").isEqualTo("FORBIDDEN")
        assertThat(user.execute("{ account(id: \"$me\") { banRecords(filter: { active: { eq: true } }) { totalCount } } }").get("account.banRecords.totalCount")).isEqualTo(1)
    }

    @Test
    fun `a row of another account is null by id without an error, and a list without the grant is refused`() {
        val (me, user) = account("default")
        val foreign = seed { newAccount("me", id = me); newSetting(newAccount("other"), "secret").id.toString() }
        val byId = user.execute("{ accountSetting(id: \"$foreign\") { name } }")
        assertThat(byId.errors).isEmpty()
        assertThat(byId.get("accountSetting")).isNull()
        val anon = anonymous.execute("{ accountSettings { totalCount } }")
        assertThat(anon.classification).isEqualTo("UNAUTHORIZED")
        assertThat(anon.extension("permission")).isEqualTo("AccountSetting.list")
        assertThat(graphql.execute("{ accountSetting(id: \"$foreign\") { name } }").get("accountSetting.name")).isEqualTo("secret")
    }

    // ---- relations

    @Test
    fun `the settings of an account through a relation are refused to a stranger, and the copy in Query needs the relation grant`() {
        val (me, user) = account("default")
        val other = seed { newAccount("me", id = me); newAccount("other").also { newSetting(it, "private") } }
        val own = user.execute("{ account(id: \"${id(other)}\") { nickname ownSettings { totalCount } } }")
        assertThat(own.classification).isEqualTo("FORBIDDEN")
        assertThat(own.get("account.nickname")).describedAs("the refusal stays inside the relation").isEqualTo("other")
        assertThat(own.get("account.ownSettings")).isNull()
        assertThat(graphql.execute("{ account(id: \"${id(other)}\") { ownSettings { totalCount } } }").get("account.ownSettings.totalCount")).isEqualTo(1)
        assertThat(user.execute("{ accountOwnSettings(accountId: \"${id(other)}\") { totalCount } }").classification).isEqualTo("FORBIDDEN")
        val denied = anonymous.execute("{ accountOwnSettings(accountId: \"${id(other)}\") { totalCount } }")
        assertThat(denied.classification).isEqualTo("UNAUTHORIZED")
        assertThat(denied.extension("permission")).isEqualTo("Account.relations.ownSettings")
    }

    // ---- mutations

    @Test
    fun `moving a setting to another account is refused after the change and nothing is written`() {
        val (me, user) = account("default")
        val (mine, other) = seed { newAccount("me", id = me) to newAccount("other") }
        val setting = seed { newSetting(mine, "theme", "dark").id.toString() }
        val move = user.execute("mutation { updateAccountSetting(id: \"$setting\", expectedVersion: 0, input: { accountId: \"${id(other)}\" }) { __typename } }")
        assertThat(move.classification).isEqualTo("FORBIDDEN")
        assertThat(move.extension("permission")).isEqualTo("AccountSetting.update")
        assertThat(graphql.execute("{ accountSetting(id: \"$setting\") { version account { id } } }").get("accountSetting.account.id")).isEqualTo(id(mine))
        val ok = user.execute("mutation { updateAccountSetting(id: \"$setting\", expectedVersion: 0, input: { value: \"light\" }) { __typename ... on AccountSetting { value } } }")
        assertThat(ok.get("updateAccountSetting.value")).isEqualTo("light")
    }

    @Test
    fun `a row of a stranger cannot be updated or deleted, it is NotFound, and creating for a stranger is FORBIDDEN`() {
        val (me, user) = account("default")
        val (mine, other) = seed { newAccount("me", id = me) to newAccount("other") }
        val foreign = seed { newSetting(other, "x").id.toString() }
        val update = user.execute("mutation { updateAccountSetting(id: \"$foreign\", expectedVersion: 0, input: { value: \"y\" }) { __typename } }")
        assertThat(update.get("updateAccountSetting.__typename")).isEqualTo("NotFound")
        val delete = user.execute("mutation { deleteAccountSetting(input: { id: \"$foreign\", expectedVersion: 0 }) { __typename } }")
        assertThat(delete.get("deleteAccountSetting.__typename")).isEqualTo("NotFound")
        val create = user.execute("mutation { createAccountSetting(input: { accountId: \"${id(other)}\", name: \"n\" }) { __typename } }")
        assertThat(create.classification).isEqualTo("FORBIDDEN")
        assertThat(user.execute("mutation { createAccountSetting(input: { accountId: \"${id(mine)}\", name: \"n\" }) { __typename } }").get("createAccountSetting.__typename")).isEqualTo("AccountSetting")
        assertThat(graphql.execute("{ accountSettings { totalCount } }").get("accountSettings.totalCount")).isEqualTo(2)
    }

    @Test
    fun `anonymous and default callers get UNAUTHORIZED and FORBIDDEN with the permission, and no row is added or removed`() {
        val (me, user) = account("default")
        val account = seed { newAccount("me", id = me) }
        val ban = seed { newBan(account, "cheat").id.toString() }
        val create = "mutation { createAccountBan(input: { accountId: \"${id(account)}\", reason: \"r\" }) { __typename } }"
        val delete = "mutation { deleteAccountBan(input: { id: \"$ban\", expectedVersion: 0 }) { __typename } }"
        val anon = anonymous.execute(create)
        assertThat(anon.classification).isEqualTo("UNAUTHORIZED")
        assertThat(anon.extension("permission")).isEqualTo("AccountBan.create")
        val forbidden = user.execute(delete)
        assertThat(forbidden.classification).isEqualTo("FORBIDDEN")
        assertThat(forbidden.extension("permission")).isEqualTo("AccountBan.delete")
        assertThat(user.execute(create).classification).isEqualTo("FORBIDDEN")
        assertThat(graphql.execute("{ accountBans { totalCount } }").get("accountBans.totalCount")).isEqualTo(1)
    }

    @org.springframework.beans.factory.annotation.Autowired
    lateinit var purge: PurgeRewardPacks

    @Test
    fun `a case run inside a transaction is not subject to the roles`() {
        seed { em.persist(RewardPack().also { it.name = "hidden"; it.content = emptyList() }) }
        assertThat(graphql.execute("{ rewardPacks { totalCount } }").get("rewardPacks.totalCount")).isEqualTo(1)
        anonymousContext { assertThat(tx.execute { purge() }).isEqualTo(1) }
        assertThat(graphql.execute("{ rewardPacks { totalCount } }").get("rewardPacks.totalCount")).isEqualTo(0)
    }

    private fun anonymousContext(block: () -> Unit) {
        val previous = org.springframework.security.core.context.SecurityContextHolder.getContext()
        org.springframework.security.core.context.SecurityContextHolder.setContext(org.springframework.security.core.context.SecurityContextImpl(ru.spliterash.core.security.principal.PrincipalAuthentication(ru.spliterash.core.security.principal.SecurityPrincipal.ANONYMOUS)))
        try { block() } finally { org.springframework.security.core.context.SecurityContextHolder.setContext(previous) }
    }

    // ---- closed fields

    @Test
    fun `a closed field is read through its grant, moderator sees staffReason, nobody but admin sees the anti-cheat log`() {
        val acc = seed { newAccount("cheater") }
        seed { newBan(acc, "cheat", "seen on video", "log-1") }
        val query = "{ accountBans { nodes { reason staffReason anticheatLog } } }"
        val (_, moderator) = account("moderator")
        val m = moderator.execute(query)
        assertThat(m.get("accountBans.nodes.0.reason")).isEqualTo("cheat")
        assertThat(m.get("accountBans.nodes.0.staffReason")).isEqualTo("seen on video")
        assertThat(m.get("accountBans.nodes.0.anticheatLog")).isNull()
        assertThat(m.errors).hasSize(1)
        assertThat((m.errors.single()["path"] as List<*>).last()).isEqualTo("anticheatLog")
        assertThat(m.extension("permission")).isEqualTo("AccountBan.fields.anticheatLog.read")
        assertThat(graphql.execute(query).get("accountBans.nodes.0.anticheatLog")).isEqualTo("log-1")
    }

    @Test
    fun `the own mail is visible and the mail of another account in the same query is null with an error`() {
        val (me, user) = account("default")
        seed { newAccount("me", "me@example.org", me); newAccount("other", "other@example.org") }
        val result = user.execute("{ accounts(orderBy: [{ nickname: ASC }]) { nodes { nickname mail } } }")
        val byName = (0..1).associate { result.get("accounts.nodes.$it.nickname") to result.get("accounts.nodes.$it.mail") }
        assertThat(byName).containsEntry("me", "me@example.org").containsEntry("other", null)
        assertThat(result.errors).hasSize(1)
    }

    @Test
    fun `a closed field in the input needs its write grant, even an explicit null`() {
        val acc = seed { newAccount("a") }
        val ban = seed { newBan(acc, "r", "old").id.toString() }
        val (_, support) = account("support")
        val write = support.execute("mutation { updateAccountBan(id: \"$ban\", expectedVersion: 0, input: { staffReason: null }) { __typename } }")
        assertThat(write.classification).isEqualTo("FORBIDDEN")
        assertThat(write.extension("permission")).isEqualTo("AccountBan.fields.staffReason.write")
        val other = support.execute("mutation { updateAccountBan(id: \"$ban\", expectedVersion: 0, input: { reason: \"new\" }) { __typename ... on AccountBan { reason staffReason } } }")
        assertThat(other.get("updateAccountBan.reason")).isEqualTo("new")
        assertThat(other.get("updateAccountBan.staffReason")).isEqualTo("old")
    }

    @Test
    fun `filtering by a closed field needs an unconditional read`() {
        val (me, user) = account("default")
        seed { newAccount("me", "b@example.org", me); newAccount("o", "c@example.org") }
        val query = "{ accounts(filter: { mail: { gt: \"a\" } }) { totalCount } }"
        val conditional = user.execute(query)
        assertThat(conditional.classification).isEqualTo("FORBIDDEN")
        assertThat(conditional.extension("permission")).isEqualTo("Account.fields.mail.read")
        assertThat(anonymous.execute(query).errors).isNotEmpty()
        assertThat(graphql.execute(query).get("accounts.totalCount")).isEqualTo(2)
    }

    // ---- subscriptions

    @org.springframework.beans.factory.annotation.Autowired
    lateinit var guard: ru.spliterash.core.graphql.EntitySubscriptionEngine

    private fun <T> asPrincipal(accountId: UUID, roleNames: Set<String>, block: () -> T): T {
        val previous = org.springframework.security.core.context.SecurityContextHolder.getContext()
        val principal = ru.spliterash.core.security.principal.SecurityPrincipal(accountId, null, roleNames)
        org.springframework.security.core.context.SecurityContextHolder.setContext(org.springframework.security.core.context.SecurityContextImpl(ru.spliterash.core.security.principal.PrincipalAuthentication(principal)))
        try { return block() } finally { org.springframework.security.core.context.SecurityContextHolder.setContext(previous) }
    }

    @Test
    fun `a subscription needs its grant and a filter that keeps to the readable records`() {
        val me = UUID.randomUUID()
        val (mine, other) = seed { newAccount("me", id = me) to newAccount("other") }
        val permission = AccountSettingPermissions.Subscriptions.AccountSettingChanged
        org.assertj.core.api.Assertions.assertThatThrownBy { asPrincipal(me, setOf("default")) { guard.changes(permission, AccountSetting::class.java) } }
            .isInstanceOf(ru.spliterash.core.security.policy.PermissionDeniedException::class.java).hasMessageContaining("account.id")
        val flux = asPrincipal(me, setOf("default")) { guard.changes(permission, AccountSetting::class.java, mapOf("account" to mapOf("id" to mapOf("eq" to me.toString())))) }
        val received = java.util.concurrent.CopyOnWriteArrayList<String>()
        val subscription = flux.subscribe { received += it.name }
        try {
            graphql.execute("mutation { createAccountSetting(input: { accountId: \"${id(other)}\", name: \"foreign\" }) { __typename } }")
            graphql.execute("mutation { createAccountSetting(input: { accountId: \"${id(mine)}\", name: \"own\" }) { __typename } }")
            val deadline = System.currentTimeMillis() + 10_000
            while (received.isEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(50)
            Thread.sleep(500)
            assertThat(received).containsExactly("own")
        } finally {
            subscription.dispose()
        }
        val denied = org.junit.jupiter.api.Assertions.assertThrows(ru.spliterash.core.security.policy.PermissionDeniedException::class.java) {
            asPrincipal(UUID.randomUUID(), emptySet()) { guard.changes(AccountSettingPermissions.Subscriptions.AccountSettingChanged, AccountSetting::class.java) }
        }
        assertThat(denied.permission.key).isEqualTo("AccountSetting.subscriptions.accountSettingChanged")
    }

    // ---- permission queries

    @Test
    fun `availablePermissions lists Account update on the own account only as full string keys and ignores unknown filter values`() {
        val (me, user) = account("default")
        val (mine, other) = seed { newAccount("me", id = me) to newAccount("other") }
        val query = { a: Account -> "{ account(id: \"${id(a)}\") { availablePermissions } }" }
        assertThat(user.execute(query(mine)).get("account.availablePermissions") as List<*>).contains("Account.update", "Account.read").doesNotContain("Account.delete", "Account.list", "Account.subscribe", "Account.relations.ownSettings")
        assertThat(user.execute(query(other)).get("account.availablePermissions") as List<*>).doesNotContain("Account.update")
        val filtered = user.execute("{ account(id: \"${id(mine)}\") { availablePermissions(filter: [\"Account.update\", \"Account.create\"]) } }")
        assertThat(filtered.get("account.availablePermissions")).isEqualTo(listOf("Account.update"))
        val unknown = user.execute("{ account(id: \"${id(mine)}\") { availablePermissions(filter: [\"Account.fly\"]) } }")
        assertThat(unknown.errors).isEmpty()
        assertThat(unknown.get("account.availablePermissions")).isEqualTo(emptyList<String>())
    }

    @Test
    fun `me shows the roles and the granted permissions, conditional ones marked`() {
        val (_, user) = account("default")
        val me = user.execute("{ me { id roles permissions { key conditional } } }")
        assertThat(me.get("me.roles")).isEqualTo(listOf("default"))
        val permissions = (me.get("me.permissions") as List<*>).associate { (it as Map<*, *>).let { p -> p["key"] to p["conditional"] } }
        assertThat(permissions).containsEntry("Account.update", true).containsEntry("Account.read", false).containsEntry("Product.list", false).doesNotContainKey("AccountBan.create")
        val anon = anonymous.execute("{ me { id roles permissions { key } } }")
        assertThat(anon.get("me.id")).isNull()
        assertThat(anon.get("me.roles")).isEqualTo(emptyList<String>())
        assertThat((anon.get("me.permissions") as List<*>).map { (it as Map<*, *>)["key"] }).containsExactlyInAnyOrder("Product.list", "Product.read", "ProductCategory.list", "ProductCategory.read")
    }

    @Test
    fun `a token of an account and an anonymous caller see different roles`() {
        val (id, user) = account("moderator")
        assertThat(user.execute("{ me { id roles } }").get("me.roles")).isEqualTo(listOf("moderator"))
        assertThat(user.execute("{ me { id } }").get("me.id")).isEqualTo(id.toString())
        assertThat(anonymous.execute("{ me { roles } }").get("me.roles")).isEqualTo(emptyList<String>())
    }
}

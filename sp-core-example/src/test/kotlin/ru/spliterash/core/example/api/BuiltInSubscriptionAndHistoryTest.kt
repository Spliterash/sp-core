package ru.spliterash.core.example.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import ru.spliterash.core.data.events.ChangeKind
import ru.spliterash.core.graphql.ApiRegistry
import ru.spliterash.core.graphql.EntityEventValue
import ru.spliterash.core.graphql.EntitySubscriptionEngine
import ru.spliterash.core.graphql.api.ApiDescriptor
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/** Built-in `on<Entity>(filter, kinds)` subscriptions (incl. DELETED snapshots) and `<entity>History(id)` queries. */
class BuiltInSubscriptionAndHistoryTest : ApiTest() {
    @Autowired
    lateinit var subscriptions: EntitySubscriptionEngine

    @Autowired
    lateinit var registry: ApiRegistry

    private fun <T> asPrincipal(accountId: UUID, roleNames: Set<String>, block: () -> T): T {
        val previous = org.springframework.security.core.context.SecurityContextHolder.getContext()
        val principal = ru.spliterash.core.security.principal.SecurityPrincipal(accountId, null, roleNames)
        org.springframework.security.core.context.SecurityContextHolder.setContext(
            org.springframework.security.core.context.SecurityContextImpl(ru.spliterash.core.security.principal.PrincipalAuthentication(principal)),
        )
        try { return block() } finally { org.springframework.security.core.context.SecurityContextHolder.setContext(previous) }
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `built-in onAccountSetting delivers CREATED, UPDATED and DELETED snapshots matching filter and read policy`() {
        val me = UUID.randomUUID()
        val (mine, other) = seed { newAccount("me", id = me) to newAccount("other") }
        val desc = registry.entity("AccountSetting") as ApiDescriptor<Any>
        val filter = mapOf("account" to mapOf("id" to mapOf("eq" to mine.id.toString())))
        val flux = asPrincipal(me, setOf("default")) { subscriptions.subscribe(desc, filter, null) }
        val received = CopyOnWriteArrayList<EntityEventValue>()
        val sub = flux.subscribe { received += it }
        try {
            // Foreign setting must not be delivered.
            graphql.execute("mutation { createAccountSetting(input: { accountId: \"${other.id}\", name: \"foreign\" }) { __typename } }")
            // Own setting: create, update, delete -> all 3 kinds delivered with entity data.
            val createdId = graphql.execute("mutation { createAccountSetting(input: { accountId: \"${mine.id}\", name: \"theme\", value: \"dark\" }) { ... on AccountSetting { id } } }")
                .get("createAccountSetting.id") as String
            graphql.execute("mutation { updateAccountSetting(id: \"$createdId\", input: { value: \"light\" }) { __typename } }")
            graphql.execute("mutation { deleteAccountSetting(input: { id: \"$createdId\" }) { __typename } }")

            val deadline = System.currentTimeMillis() + 10_000
            while (received.size < 3 && System.currentTimeMillis() < deadline) Thread.sleep(50)
            Thread.sleep(200)

            assertThat(received.map { it.kind }).containsExactly(ChangeKind.CREATED, ChangeKind.UPDATED, ChangeKind.DELETED)
            assertThat(received.map { it.id.toString() }).containsOnly(createdId)
            val deletedEntity = received[2].entity as AccountSetting
            assertThat(deletedEntity.name).isEqualTo("theme")
            assertThat(deletedEntity.value).isEqualTo("light")
            assertThat(deletedEntity.account.id).isEqualTo(mine.id)
        } finally {
            sub.dispose()
        }
    }

    @Test
    fun `root productCategoryHistory returns revisions even after deletion and supports full table feed`() {
        val id1 = graphql.execute("mutation { createProductCategory(input: { name: \"Cat1\", position: 1 }) { ... on ProductCategory { id } } }")
            .get("createProductCategory.id") as String
        graphql.execute("mutation { updateProductCategory(id: \"$id1\", input: { name: \"Cat1-Renamed\" }) { __typename } }")
        graphql.execute("mutation { deleteProductCategory(input: { id: \"$id1\" }) { __typename } }")

        val byId = graphql.execute("{ productCategoryHistory(id: \"$id1\") { kind snapshot { id name } } }")
        assertThat(byId.errors).isEmpty()
        assertThat((0..2).map { byId.get("productCategoryHistory.$it.kind") }).containsExactly("DELETED", "UPDATED", "CREATED")
        assertThat(byId.get("productCategoryHistory.0.snapshot.name")).isEqualTo("Cat1-Renamed")

        val all = graphql.execute("{ productCategoryHistory(limit: 10) { kind snapshot { id } } }")
        assertThat(all.errors).isEmpty()
        assertThat((all.get("productCategoryHistory") as List<*>).size).isGreaterThanOrEqualTo(3)
    }
}

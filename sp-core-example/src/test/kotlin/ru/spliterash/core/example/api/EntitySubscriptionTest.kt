package ru.spliterash.core.example.api

import ru.spliterash.core.security.policy.PermissionDeniedException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.core.context.SecurityContextImpl
import reactor.core.Disposable
import ru.spliterash.core.data.events.ChangeKind
import ru.spliterash.core.graphql.ApiRegistry
import ru.spliterash.core.graphql.BadRequestException
import ru.spliterash.core.graphql.EntityEventValue
import ru.spliterash.core.graphql.EntitySubscriptionEngine
import ru.spliterash.core.graphql.api.ApiDescriptor
import ru.spliterash.core.security.principal.PrincipalAuthentication
import ru.spliterash.core.security.principal.SecurityPrincipal
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch

/** How a change finds its subscribers: one load per change, filters and rights in memory, nobody waits for a slow client. */
class EntitySubscriptionTest : ApiTest() {
    @Autowired
    lateinit var subscriptions: EntitySubscriptionEngine

    @Autowired
    lateinit var registry: ApiRegistry

    private val open = ArrayList<Disposable>()

    @AfterEach
    fun close() = open.forEach(Disposable::dispose)

    @Suppress("UNCHECKED_CAST")
    private fun subscribe(
        type: String, filter: Map<String, Any?>? = null, kinds: List<String>? = null, accountId: UUID = ADMIN, role: String = "admin",
        onEvent: (EntityEventValue) -> Unit = {},
    ): List<EntityEventValue> {
        val previous = SecurityContextHolder.getContext()
        SecurityContextHolder.setContext(SecurityContextImpl(PrincipalAuthentication(SecurityPrincipal(accountId, null, setOf(role)))))
        val flux = try {
            subscriptions.subscribe(registry.entity(type) as ApiDescriptor<Any>, filter, kinds)
        } finally {
            SecurityContextHolder.setContext(previous)
        }
        val received = CopyOnWriteArrayList<EntityEventValue>()
        open += flux.subscribe { onEvent(it); received += it }
        return received
    }

    private fun reposition(id: String, position: Int) =
        graphql.execute("mutation { updateProductCategory(id: \"$id\", input: { position: $position }) { __typename } }")

    private fun until(condition: () -> Boolean) = await().atMost(Duration.ofSeconds(10)).pollInterval(Duration.ofMillis(20)).until(condition)

    /** A category whose creation is already delivered, so the subscriptions opened next do not see it. */
    private fun announced(name: String): String {
        val created = subscribe("ProductCategory", mapOf("name" to mapOf("eq" to name)))
        return category(name).also { until { created.isNotEmpty() } }
    }

    @Test
    fun `a change is loaded once for all its subscribers`() {
        val id = announced("one")
        val all = (1..50).map { subscribe("ProductCategory", mapOf("name" to mapOf("eq" to "one"))) }
        val others = (1..50).map { subscribe("ProductCategory", mapOf("id" to mapOf("eq" to UUID.randomUUID().toString()))) }
        val statistics = em.entityManagerFactory.unwrap(org.hibernate.SessionFactory::class.java).statistics.also { it.isStatisticsEnabled = true }
        val before = statistics.prepareStatementCount
        reposition(id, 1)
        until { all.all { it.size == 1 } }
        val withSubscribers = statistics.prepareStatementCount - before

        close()
        val alone = statistics.prepareStatementCount
        reposition(id, 2)
        assertThat(withSubscribers).describedAs("one more read than without subscribers").isEqualTo(statistics.prepareStatementCount - alone + 1)
        assertThat(others).allSatisfy { assertThat(it).isEmpty() }
    }

    @Test
    fun `a slow subscriber delays neither the mutation nor the others`() {
        val id = announced("slow")
        val release = CountDownLatch(1)
        subscribe("ProductCategory") { release.await() }
        val quick = subscribe("ProductCategory")
        try {
            assertThat(reposition(id, 1).errors).isEmpty()
            assertThat(reposition(id, 2).errors).isEmpty()
            until { quick.size == 2 }
        } finally {
            release.countDown()
        }
    }

    @Test
    fun `a subscription is whole or refused, the connection of an account keeps it to the own records`() {
        val me = UUID.randomUUID()
        val (mine, other) = seed { newAccount("me", id = me) to newAccount("other") }
        assertThatThrownBy { subscribe("AccountSetting", accountId = me, role = "default") }.isInstanceOf(PermissionDeniedException::class.java).hasMessageContaining("account.id")
        val received = CopyOnWriteArrayList<Any?>()
        val own = harness.asAccount(me, listOf("default"))
        open += own.subscribe("subscription { onAccountOwnSettings { id kind } }").subscribe { received += it.get("onAccountOwnSettings") }
        assertThatThrownBy { own.subscribe("subscription { onAccountOwnSettings(accountId: \"${other.id}\") { id } }").blockFirst(Duration.ofMillis(300)) }.hasMessageContaining("account.id")
        seed { newSetting(other, "foreign") }
        val setting = seed { newSetting(mine, "own") }
        seed { em.remove(em.find(AccountSetting::class.java, setting.id)) }

        until { received.size == 2 }
        assertThat(received).containsExactly(mapOf("id" to setting.id.toString(), "kind" to "CREATED"), mapOf("id" to setting.id.toString(), "kind" to "DELETED"))
    }

    @Test
    fun `kinds select the changes`() {
        val received = subscribe("ProductCategory", kinds = listOf("DELETED"))
        val id = category("kinds")
        reposition(id, 3)
        graphql.execute("mutation { deleteProductCategory(input: { id: \"$id\" }) { __typename } }")
        until { received.isNotEmpty() }
        assertThat(received.map { it.kind }).containsExactly(ChangeKind.DELETED)
    }

    /** The same filter as SQL in a query and in memory in a subscription, for live and for deleted rows. */
    @Test
    fun `a filter means the same in a query and in a subscription`() {
        val ids = seed {
            val (a, b) = newCategory("Alpha", 1) to newCategory("beta_100%", 2)
            val pack = RewardPack().also { it.name = "Gold"; it.content = listOf(CoinsContent(5)); em.persist(it) }
            listOf(newProduct("Knife", 10, a, pack), newProduct("knife 2", 20, b), newProduct("Pistol\\s", 30, a), newProduct("100%", 11, b, pack)).map { it.id }
        }
        fun f(vararg p: Pair<String, Any?>) = mapOf(*p)
        val filters = listOf(
            f("title" to f("eq" to "Knife")), f("title" to f("in" to listOf("Knife", "100%"))), f("title" to f("like" to "NIFE")), f("title" to f("like" to "%")),
            f("title" to f("like" to "\\s")), f("title" to f("startsWith" to "kn")), f("price" to f("ge" to 10, "lt" to 30)), f("price" to f("between" to f("from" to 15, "to" to 30))),
            f("pack" to f("name" to f("eq" to "Gold"))), f("not" to f("pack" to f("name" to f("eq" to "Gold")))), f("pack" to f("name" to f("isNull" to true))),
            f("pack" to f("id" to f("isNull" to false))), f("category" to f("name" to f("startsWith" to "alp"))), f("not" to f("title" to f("eq" to "Knife"))),
            f("or" to listOf(f("price" to f("eq" to 30)), f("pack" to f("name" to f("eq" to "Gold"))))), f("and" to listOf(f("price" to f("eq" to 10)), f("title" to f("eq" to "Knife")))),
            f("or" to emptyList<Any>()), f("not" to emptyMap<String, Any>()), f("category" to emptyMap<String, Any>()), f("id" to f("in" to ids.take(2).map { it.toString() })),
        )
        val expected = filters.map { filter ->
            val r = graphql.execute("query(\$f: ProductFilter) { products(filter: \$f) { nodes { id } } }", mapOf("f" to filter))
            assertThat(r.errors).describedAs("$filter").isEmpty()
            (r.get("products.nodes") as List<*>).map { UUID.fromString((it as Map<*, *>)["id"] as String) }.toSet()
        }
        val received = filters.map { subscribe("Product", it) }
        val everything = subscribe("Product")
        ids.forEach { id -> seed { em.find(CatalogProduct::class.java, id).updatedAt = Instant.now() } }
        // An update is read again when it is delivered, so the records must outlive it.
        until { everything.count { it.kind == ChangeKind.UPDATED } == ids.size }
        ids.forEach { id -> seed { em.remove(em.find(CatalogProduct::class.java, id)) } }

        until { everything.count { it.kind == ChangeKind.DELETED } == ids.size }
        Thread.sleep(300)
        filters.forEachIndexed { i, filter ->
            assertThat(received[i].filter { it.kind == ChangeKind.DELETED }.map { it.id }.toSet()).describedAs("deleted, $filter").isEqualTo(expected[i])
            assertThat(received[i].filter { it.kind == ChangeKind.UPDATED }.map { it.id }.toSet()).describedAs("updated, $filter").isEqualTo(expected[i])
        }
    }

    @Test
    fun `a filter that only the database can answer is refused`() {
        for (filter in listOf(mapOf("name" to mapOf("search" to "x")), mapOf("name" to mapOf("lt" to "x")))) {
            assertThatThrownBy { subscribe("ProductCategory", filter) }.isInstanceOf(BadRequestException::class.java).hasMessageContaining("not supported in a subscription")
        }
    }

    @Test
    fun `a deleted entity keeps the types of its JSON columns`() {
        val pack = seed { RewardPack().also { it.name = "p"; it.content = listOf(CoinsContent(5)); em.persist(it) } }
        val received = subscribe("RewardPack")
        seed { em.remove(em.find(RewardPack::class.java, pack.id)) }
        until { received.isNotEmpty() }
        assertThat((received.single().entity as RewardPack).content).containsExactly(CoinsContent(5))
    }

    @Test
    fun `an entity without subscriptions has none`() {
        assertThatThrownBy { subscribe("Warehouse") }.isInstanceOf(IllegalStateException::class.java).hasMessageContaining("@Api(subscribe = true)")
    }
}

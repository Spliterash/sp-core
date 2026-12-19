package ru.spliterash.core.example.api

import jakarta.persistence.EntityManager
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.TestPropertySource
import ru.spliterash.core.example.ExampleApplication
import ru.spliterash.core.test.GraphQlHarness
import ru.spliterash.core.test.PostgresTest

/** Counts the executions of scheduled operations: each one runs the document once, under the rights of its author. */
class CountingAuthor(private val inner: ru.spliterash.core.graphql.scheduled.OperationAuthor) : ru.spliterash.core.graphql.scheduled.OperationAuthor {
    val runs = java.util.concurrent.atomic.AtomicInteger()
    override fun current(): java.util.UUID? = inner.current()
    override fun <T> runAs(accountId: java.util.UUID?, block: () -> T): T { runs.incrementAndGet(); return inner.runAs(accountId, block) }
}

/** The accounts of the tests and their roles: what an application keeps in its own tables. */
class MutableRoles : ru.spliterash.core.security.principal.PrincipalResolver {
    val roles = java.util.concurrent.ConcurrentHashMap<java.util.UUID, Set<String>>()

    override fun fromJwt(jwt: org.springframework.security.oauth2.jwt.Jwt, tokenRoles: Set<String>) =
        ru.spliterash.core.security.principal.SecurityPrincipal(java.util.UUID.fromString(jwt.subject), null, tokenRoles)

    override fun byAccountId(accountId: java.util.UUID) = roles[accountId]?.let { ru.spliterash.core.security.principal.SecurityPrincipal(accountId, null, it) }
}

@org.springframework.boot.test.context.TestConfiguration
class TestPolicyConfig {
    @org.springframework.context.annotation.Bean
    fun mutableRoles() = MutableRoles()

    @org.springframework.context.annotation.Bean
    fun countingAuthor(contexts: ru.spliterash.core.security.principal.SecurityContexts) = CountingAuthor(ru.spliterash.core.graphql.SecurityOperationAuthor(contexts))
}

/** A Spring context on PostgreSQL 17 with the schema created from the entities; the GraphQL API is exercised without HTTP. */
@SpringBootTest(classes = [ExampleApplication::class, TestPolicyConfig::class])
@TestPropertySource(
    properties = [
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "spring.jpa.properties.jakarta.persistence.create-database-schemas=true",
        // The static SQL of the application runs after Hibernate created the tables, as the migrations do.
        "spring.jpa.defer-datasource-initialization=true",
        "spring.sql.init.mode=always",
        "spring.sql.init.schema-locations=classpath:META-INF/sp-core/static/after/scheduled_tasks.sql,classpath:db/static/after/100_catalog_constraints.sql,classpath:META-INF/sp-core/static/after/200_spcore_searchable.sql,classpath:META-INF/sp-core/static/after/templated_shop_item.sql,classpath:META-INF/sp-core/static/after/templated_shop_tier.sql",
    ],
)
abstract class ApiTest : PostgresTest() {
    @Autowired
    lateinit var roles: MutableRoles

    @Autowired
    lateinit var harness: GraphQlHarness

    /** The caller of most tests: an administrator, so the tests of an operation do not depend on the roles. */
    val graphql: GraphQlHarness get() = harness.asAccount(ADMIN, listOf("admin"))

    val anonymous: GraphQlHarness get() = harness.asAnonymous()

    /** A new account that has [roleNames]; its calls are made through the returned harness. */
    fun account(vararg roleNames: String): Pair<java.util.UUID, GraphQlHarness> {
        val id = java.util.UUID.randomUUID()
        roles.roles[id] = roleNames.toSet()
        return id to harness.asAccount(id, roleNames.toList())
    }

    companion object {
        val ADMIN: java.util.UUID = java.util.UUID(0, 1)
    }

    @Autowired
    lateinit var dataSource: javax.sql.DataSource

    @org.junit.jupiter.api.BeforeEach
    fun emptyTables() {
        roles.roles.clear()
        roles.roles[ADMIN] = setOf("admin")
        ru.spliterash.core.test.PostgresServer.truncateAll(dataSource)
    }

    @Autowired
    lateinit var tx: TransactionTemplate

    @Autowired
    lateinit var em: EntityManager

    /** Writes test data straight through JPA, so a query test does not depend on the mutations. */
    fun <T> seed(block: () -> T): T = tx.execute { block() }!!

    fun newCategory(name: String, position: Int = 0) = ProductCategory().also { it.name = name; it.position = position; em.persist(it) }

    fun newAccount(nickname: String, mail: String? = null, id: java.util.UUID? = null) =
        Account().also { it.nickname = nickname; it.mail = mail; if (id != null) it.id = id; em.persist(it) }

    fun newSetting(account: Account, name: String, value: String? = null) = AccountSetting().also { it.account = account; it.name = name; it.value = value; em.persist(it) }

    fun newBan(account: Account, reason: String, staff: String? = null, log: String? = null, active: Boolean = true) =
        AccountBan().also { it.account = account; it.reason = reason; it.staffReason = staff; it.anticheatLog = log; it.active = active; em.persist(it) }

    fun newProduct(title: String, price: Int, category: ProductCategory, pack: RewardPack? = null) =
        CatalogProduct().also { it.title = title; it.price = price; it.category = category; it.pack = pack; em.persist(it) }

    /** Creates a category and returns its id. */
    fun category(name: String, position: Int = 0): String {
        val result = graphql.execute(
            "mutation(\$i: CreateProductCategoryInput!) { createProductCategory(input: \$i) { __typename ... on ProductCategory { id } } }",
            mapOf("i" to mapOf("name" to name, "position" to position)),
        )
        check(result.get("createProductCategory.__typename") == "ProductCategory") { result.toString() }
        return result.get("createProductCategory.id") as String
    }
}

package ru.spliterash.core.example.api

import jakarta.persistence.EntityManager
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.TestPropertySource
import ru.spliterash.core.example.ExampleApplication
import ru.spliterash.core.test.GraphQlHarness
import ru.spliterash.core.test.PostgresTest

/** Counts the executions of scheduled operations: each one runs the document once, under the author's rights. */
class CountingAuthor : ru.spliterash.core.graphql.scheduled.OperationAuthor {
    val runs = java.util.concurrent.atomic.AtomicInteger()
    override fun current(): java.util.UUID? = null
    override fun <T> runAs(accountId: java.util.UUID?, block: () -> T): T { runs.incrementAndGet(); return block() }
}

@org.springframework.boot.test.context.TestConfiguration
class TestPolicyConfig {
    @org.springframework.context.annotation.Bean
    fun countingAuthor() = CountingAuthor()

    @org.springframework.context.annotation.Bean
    @org.springframework.context.annotation.Primary
    fun testPolicy() = ru.spliterash.core.test.ConfigurablePolicy()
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
        "spring.sql.init.schema-locations=classpath:META-INF/sp-core/static/after/scheduled_tasks.sql,classpath:db/static/after/100_catalog_constraints.sql,classpath:META-INF/sp-core/static/after/200_spcore_searchable.sql",
    ],
)
abstract class ApiTest : PostgresTest() {
    @Autowired
    lateinit var policy: ru.spliterash.core.test.ConfigurablePolicy

    @Autowired
    lateinit var graphql: GraphQlHarness

    @Autowired
    lateinit var dataSource: javax.sql.DataSource

    @org.junit.jupiter.api.BeforeEach
    fun emptyTables() {
        policy.reset()
        ru.spliterash.core.test.PostgresServer.truncateAll(dataSource)
    }

    @Autowired
    lateinit var tx: TransactionTemplate

    @Autowired
    lateinit var em: EntityManager

    /** Writes test data straight through JPA, so a query test does not depend on the mutations. */
    fun <T> seed(block: () -> T): T = tx.execute { block() }!!

    fun newCategory(name: String, position: Int = 0) = ProductCategory().also { it.name = name; it.position = position; em.persist(it) }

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

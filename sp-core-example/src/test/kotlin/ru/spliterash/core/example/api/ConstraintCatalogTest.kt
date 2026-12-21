package ru.spliterash.core.example.api

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import ru.spliterash.core.graphql.ConstraintCatalogVerifier
import java.util.UUID

/** The catalog of constraints (manifest) against the real PostgreSQL schema, and the translation of every kind of violation. */
class ConstraintCatalogTest : ApiTest() {
    @Autowired
    lateinit var verifier: ConstraintCatalogVerifier

    private val createProduct = "mutation(\$i: CreateProductInput!) { createProduct(input: \$i) { __typename ... on ValidationFailed { violations { path code } } } }"
    private val createCategory = "mutation(\$i: CreateProductCategoryInput!) { createProductCategory(input: \$i) { __typename ... on ValidationFailed { violations { path code } } } }"

    private fun pack(name: String): String =
        graphql.execute(
            "mutation(\$i: CreateRewardPackInput!) { createRewardPack(input: \$i) { ... on RewardPack { id } } }",
            mapOf("i" to mapOf("name" to name, "content" to emptyList<Any>())),
        ).get("createRewardPack.id") as String

    @Test
    fun `the catalog and the database agree on the example`() {
        assertThat(verifier.problems()).isEmpty()
    }

    @Test
    fun `a database constraint without a catalog entry fails the check, and a missing one too`() {
        dataSource.connection.use { it.createStatement().execute("alter table product_category add constraint uq_extra unique (position, name)") }
        try {
            assertThat(verifier.problems()).singleElement().asString().contains("uq_extra").contains("not in the constraint catalog")
        } finally {
            dataSource.connection.use { it.createStatement().execute("alter table product_category drop constraint uq_extra") }
        }
        dataSource.connection.use { it.createStatement().execute("alter table product_category drop constraint ck_product_category_position") }
        try {
            assertThat(verifier.problems()).singleElement().asString().contains("ck_product_category_position").contains("does not exist")
        } finally {
            dataSource.connection.use { it.createStatement().execute("alter table product_category add constraint ck_product_category_position check (position <= 1000)") }
        }
    }

    @Test
    fun `an update that makes a name duplicate is a violation of name`() {
        category("taken")
        val other = category("free")
        val r = graphql.execute("mutation { updateProductCategory(id: \"$other\", expectedVersion: 0, input: { name: \"taken\" }) { __typename ... on ValidationFailed { violations { path code } } } }")
        assertThat(r.get("updateProductCategory.__typename")).describedAs(r.toString()).isEqualTo("ValidationFailed")
        assertThat(r.get("updateProductCategory.violations.0.path")).isEqualTo(listOf("name"))
        assertThat(r.get("updateProductCategory.violations.0.code")).isEqualTo("unique")
    }

    @Test
    fun `a check constraint is reported with its name against the field`() {
        val r = graphql.execute(createCategory, mapOf("i" to mapOf("name" to "high", "position" to 5000)))
        assertThat(r.get("createProductCategory.__typename")).describedAs(r.toString()).isEqualTo("ValidationFailed")
        assertThat(r.get("createProductCategory.violations.0.path")).isEqualTo(listOf("position"))
        assertThat(r.get("createProductCategory.violations.0.code")).isEqualTo("check.ck_product_category_position")
    }

    @Test
    fun `an exclusion constraint is a violation of every field it covers`() {
        val category = category("c")
        val pack = pack("p")
        val input = mapOf("title" to "a", "price" to 10, "categoryId" to category, "packId" to pack)
        assertThat(graphql.execute(createProduct, mapOf("i" to input)).get("createProduct.__typename")).isEqualTo("Product")
        val r = graphql.execute(createProduct, mapOf("i" to input + ("title" to "b")))
        assertThat(r.get("createProduct.__typename")).describedAs(r.toString()).isEqualTo("ValidationFailed")
        assertThat((0..1).map { r.get("createProduct.violations.$it.path") }).containsExactlyInAnyOrder(listOf("packId"), listOf("price"))
        assertThat(r.get("createProduct.violations.0.code")).isEqualTo("exclusion")
    }

    @Test
    fun `a foreign key violated by the write is the reference field, and by the delete it is HasReferences`() {
        val missing = graphql.execute(createProduct, mapOf("i" to mapOf("title" to "x", "categoryId" to UUID.randomUUID().toString())))
        assertThat(missing.get("createProduct.violations.0.path")).isEqualTo(listOf("categoryId"))
        assertThat(missing.get("createProduct.violations.0.code")).isEqualTo("reference.notFound")

        val category = category("used")
        graphql.execute(createProduct, mapOf("i" to mapOf("title" to "y", "categoryId" to category)))
        val delete = graphql.execute("mutation { deleteProductCategory(input: { id: \"$category\", expectedVersion: 0 }) { __typename } }")
        assertThat(delete.get("deleteProductCategory.__typename")).isEqualTo("HasReferences")
    }

    @Test
    fun `a constraint the catalog does not know is an internal error and is logged`() {
        val appender = ListAppender<ILoggingEvent>().also { it.start() }
        val logger = LoggerFactory.getLogger("ru.spliterash.core.graphql.ApiConstraintResolver") as Logger
        logger.addAppender(appender)
        dataSource.connection.use { it.createStatement().execute("alter table product_category add constraint uq_hidden unique (position)") }
        try {
            category("one", 3)
            val r = graphql.execute(createCategory, mapOf("i" to mapOf("name" to "two", "position" to 3)))
            assertThat(r.classification).describedAs(r.toString()).isEqualTo("INTERNAL_ERROR")
            assertThat(appender.list.filter { it.level == Level.ERROR }.map { it.formattedMessage }).anyMatch { "uq_hidden" in it }
        } finally {
            logger.detachAppender(appender)
            dataSource.connection.use { it.createStatement().execute("alter table product_category drop constraint uq_hidden") }
        }
    }
}

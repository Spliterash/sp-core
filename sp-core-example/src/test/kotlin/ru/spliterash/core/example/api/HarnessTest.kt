package ru.spliterash.core.example.api

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import ru.spliterash.core.test.assertSql

class HarnessTest : ApiTest() {
    @Autowired
    lateinit var descriptors: List<ru.spliterash.core.graphql.api.ApiDescriptor<*>>

    @Autowired
    lateinit var manifest: ru.spliterash.core.graphql.Manifest

    @Test
    fun `assertSql passes for one statement and fails with the list of statements for two`() {
        seed { newCategory("one", 1) }
        assertSql(1) { em.createQuery("select c from ProductCategory c").resultList }
        assertThatThrownBy {
            assertSql(1) {
                em.createQuery("select c from ProductCategory c").resultList
                em.createQuery("select p from CatalogProduct p").resultList
            }
        }.hasMessageContaining("Expected 1 SQL statements but 2").hasMessageContaining("product_category").hasMessageContaining("catalog_product")
    }

    @Test
    fun `every entity of the manifest has a descriptor bean`() {
        assertThat(descriptors.map { it.name }).containsExactlyInAnyOrderElementsOf(manifest.entities.map { it.name })
    }
}

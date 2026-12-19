package ru.spliterash.core.data.entity

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.WebApplicationType
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.persistence.autoconfigure.EntityScan
import org.springframework.context.ConfigurableApplicationContext
import ru.spliterash.core.data.entity.rules.collection.ParentWithList
import ru.spliterash.core.data.entity.rules.element.WithElementCollection
import ru.spliterash.core.data.entity.rules.inverse.InverseOwner
import ru.spliterash.core.data.entity.rules.scalars.WithScalarArrays
import ru.spliterash.core.test.PostgresServer

/** Every case starts a context that scans only the package of its own model (see `rules`). */
class ModelRulesVerifierTest {
    @SpringBootConfiguration @EnableAutoConfiguration @EntityScan(basePackageClasses = [ParentWithList::class]) class Collections
    @SpringBootConfiguration @EnableAutoConfiguration @EntityScan(basePackageClasses = [WithElementCollection::class]) class ElementCollections
    @SpringBootConfiguration @EnableAutoConfiguration @EntityScan(basePackageClasses = [InverseOwner::class]) class Inverse
    @SpringBootConfiguration @EnableAutoConfiguration @EntityScan(basePackageClasses = [WithScalarArrays::class]) class Scalars

    private fun start(config: Class<*>): ConfigurableApplicationContext =
        SpringApplicationBuilder(config).web(WebApplicationType.NONE).run(
            "--spring.datasource.url=" + PostgresServer.newDatabase(),
            "--spring.datasource.username=" + PostgresServer.container.username,
            "--spring.datasource.password=" + PostgresServer.container.password,
            "--spring.jpa.hibernate.ddl-auto=create-drop",
            "--spring.flyway.enabled=false",
            "--spring.main.banner-mode=off",
        )

    @Test
    fun `a collection of entities stops the startup and names entity and attribute`() {
        assertThatThrownBy { start(Collections::class.java) }.hasStackTraceContaining("ParentWithList.children")
    }

    @Test
    fun `an element collection stops the startup`() {
        assertThatThrownBy { start(ElementCollections::class.java) }.hasStackTraceContaining("WithElementCollection.labels")
    }

    @Test
    fun `an inverse one-to-one stops the startup`() {
        assertThatThrownBy { start(Inverse::class.java) }.hasStackTraceContaining("InverseOwner.detail")
    }

    @Test
    fun `scalar arrays and plain to-one links are fine`() {
        start(Scalars::class.java).use { assertThat(it.isActive).isTrue() }
    }
}

package ru.spliterash.core.json

import org.assertj.core.api.Assertions.assertThat
import org.hibernate.cfg.MappingSettings
import org.hibernate.type.format.jackson.Jackson3JsonFormatMapper
import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration
import org.springframework.boot.test.context.runner.ApplicationContextRunner

class SpCoreJsonAutoConfigurationTest {
    private val runner = ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration::class.java, SpCoreJsonAutoConfiguration::class.java))

    @Test
    fun `customizer puts a Jackson 3 mapper into the Hibernate properties`() {
        runner.run { context ->
            val customizer = context.getBean(HibernatePropertiesCustomizer::class.java)
            val properties = mutableMapOf<String, Any>()
            customizer.customize(properties)
            assertThat(properties[MappingSettings.JSON_FORMAT_MAPPER]).isInstanceOf(Jackson3JsonFormatMapper::class.java)
        }
    }

    @Test
    fun `an explicit value is kept`() {
        runner.run { context ->
            val properties = mutableMapOf<String, Any>(MappingSettings.JSON_FORMAT_MAPPER to "explicit")
            context.getBean(HibernatePropertiesCustomizer::class.java).customize(properties)
            assertThat(properties[MappingSettings.JSON_FORMAT_MAPPER]).isEqualTo("explicit")
        }
    }

    @Test
    fun `registered through AutoConfiguration imports`() {
        val imports = javaClass.classLoader.getResources("META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports")
            .asSequence().flatMap { it.readText().lines() }.toList()
        assertThat(imports).contains(SpCoreJsonAutoConfiguration::class.java.name)
    }
}

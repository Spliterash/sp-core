package ru.spliterash.core.json

import org.hibernate.cfg.MappingSettings
import org.hibernate.type.format.jackson.Jackson3JsonFormatMapper
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration
import org.springframework.context.annotation.Bean
import tools.jackson.databind.json.JsonMapper

/**
 * Makes Hibernate write `@JdbcTypeCode(SqlTypes.JSON)` columns with the Spring `JsonMapper` (Jackson 3).
 *
 * Without it Hibernate 7 prefers Jackson 2 whenever `com.fasterxml.jackson.databind` is on the classpath,
 * which any transitive dependency can bring in.
 */
@AutoConfiguration(after = [JacksonAutoConfiguration::class], before = [HibernateJpaAutoConfiguration::class])
@ConditionalOnClass(Jackson3JsonFormatMapper::class, HibernatePropertiesCustomizer::class)
@ConditionalOnBean(JsonMapper::class)
class SpCoreJsonAutoConfiguration {
    @Bean
    fun spCoreJsonFormatMapper(mapper: JsonMapper) = HibernatePropertiesCustomizer { properties ->
        // spring.jpa.properties.* is already in the map, so an explicit user setting wins.
        properties.putIfAbsent(MappingSettings.JSON_FORMAT_MAPPER, Jackson3JsonFormatMapper(mapper))
    }
}

package ru.spliterash.core.data.config

import jakarta.persistence.EntityManagerFactory
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import ru.spliterash.core.data.entity.ModelRulesVerifier

/** Data layer basics: the settings and the model rules. */
@AutoConfiguration
@EnableConfigurationProperties(SpCoreProperties::class)
class SpCoreDataAutoConfiguration {
    @Bean
    fun spCoreModelRulesVerifier(entityManagerFactory: EntityManagerFactory, properties: SpCoreProperties) =
        ModelRulesVerifier(entityManagerFactory, properties)
}

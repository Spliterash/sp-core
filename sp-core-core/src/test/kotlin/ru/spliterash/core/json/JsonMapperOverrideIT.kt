package ru.spliterash.core.json

import jakarta.persistence.EntityManagerFactory
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.engine.spi.SessionFactoryImplementor
import org.hibernate.type.format.jackson.JacksonJsonFormatMapper
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource

@SpringBootTest(
    classes = [JsonTestApp::class],
    properties = ["spring.jpa.properties.hibernate.type.json_format_mapper=org.hibernate.type.format.jackson.JacksonJsonFormatMapper"],
)
class JsonMapperOverrideIT {
    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) = PostgresIT.register(registry)
    }

    @Autowired lateinit var emf: EntityManagerFactory

    @Test
    fun `explicit user setting is not overridden`() {
        val mapper = emf.unwrap(SessionFactoryImplementor::class.java).sessionFactoryOptions.jsonFormatMapper
        assertThat(mapper).isInstanceOf(JacksonJsonFormatMapper::class.java)
    }
}

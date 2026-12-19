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

/** Control for Jackson3JsonMapperIT: without the sp-core auto-configuration Jackson 2 does win, so the fix is what matters. */
@SpringBootTest(
    classes = [JsonTestApp::class],
    properties = ["spring.autoconfigure.exclude=ru.spliterash.core.json.SpCoreJsonAutoConfiguration"],
)
class Jackson2HijackControlIT {
    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) = PostgresIT.register(registry)
    }

    @Autowired lateinit var emf: EntityManagerFactory

    @Test
    fun `Hibernate picks Jackson 2 when the sp-core auto-configuration is excluded`() {
        val mapper = emf.unwrap(SessionFactoryImplementor::class.java).sessionFactoryOptions.jsonFormatMapper
        assertThat(mapper).isInstanceOf(JacksonJsonFormatMapper::class.java)
    }
}

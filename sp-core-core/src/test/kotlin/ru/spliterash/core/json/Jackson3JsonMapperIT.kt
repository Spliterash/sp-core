package ru.spliterash.core.json

import jakarta.persistence.EntityManagerFactory
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.engine.spi.SessionFactoryImplementor
import org.hibernate.type.format.jackson.Jackson3JsonFormatMapper
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.util.UUID

@SpringBootTest(classes = [JsonTestApp::class])
class Jackson3JsonMapperIT {
    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) = PostgresIT.register(registry)
    }

    @Autowired lateinit var emf: EntityManagerFactory
    @Autowired lateinit var jdbc: JdbcTemplate
    @Autowired lateinit var service: InsertService

    @Test
    fun `Jackson 2 is on the classpath but Hibernate uses Jackson 3`() {
        assertThat(Class.forName("com.fasterxml.jackson.databind.ObjectMapper")).isNotNull
        val mapper = emf.unwrap(SessionFactoryImplementor::class.java).sessionFactoryOptions.jsonFormatMapper
        assertThat(mapper).isInstanceOf(Jackson3JsonFormatMapper::class.java)
    }

    @Test
    fun `Kotlin default of a missing property is applied when reading`() {
        val id = UUID.randomUUID()
        jdbc.update("insert into json_doc(id, payload) values (?, ?::jsonb)", id, """{"name":"legacy"}""")
        val doc = emf.createEntityManager().use { it.find(JsonDoc::class.java, id) }
        assertThat(doc.payload).isEqualTo(Payload("legacy", 7))
    }

    @Test
    fun `round trip through PostgreSQL jsonb`() {
        service.insert("round-trip")
        val json = jdbc.queryForObject("select payload::text from json_doc where payload->>'name' = 'round-trip'", String::class.java)!!
        assertThat(json).contains("\"count\": 7").contains("\"name\": \"round-trip\"")
        val id = jdbc.queryForObject("select id from json_doc where payload->>'name' = 'round-trip'", UUID::class.java)
        val back = emf.createEntityManager().use { it.find(JsonDoc::class.java, id) }
        assertThat(back.payload).isEqualTo(Payload("round-trip", 7))
    }
}

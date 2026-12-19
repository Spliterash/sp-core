package ru.spliterash.core.data.entity.json

import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo
import jakarta.persistence.Entity
import jakarta.persistence.EntityManager
import jakarta.persistence.PersistenceContext
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.persistence.autoconfigure.EntityScan
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import ru.spliterash.core.data.DataTest
import ru.spliterash.core.data.entity.BaseEntity

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes(JsonSubTypes.Type(Circle::class, name = "circle"), JsonSubTypes.Type(Square::class, name = "square"))
sealed interface Shape

data class Circle(val radius: Int) : Shape
data class Square(val side: Int) : Shape

@Entity
class Drawing : BaseEntity() {
    lateinit var title: String

    @JdbcTypeCode(SqlTypes.JSON)
    lateinit var shapes: List<Shape>
}

/** Jackson 2 is on the test classpath (see build.gradle.kts); the polymorphic JSON must still go through Jackson 3. */
@SpringBootTest(classes = [JsonMappingTest.App::class])
class JsonMappingTest : DataTest() {
    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = [Drawing::class])
    class App

    @PersistenceContext lateinit var em: EntityManager
    @Autowired lateinit var tx: TransactionTemplate
    @Autowired lateinit var jdbc: JdbcTemplate

    @Test
    fun `polymorphic JSON survives a round trip and is stored as jsonb`() {
        val drawing = Drawing().also { it.title = "poly"; it.shapes = listOf(Circle(3), Square(4)) }
        tx.executeWithoutResult { em.persist(drawing) }
        val back = tx.execute { em.find(Drawing::class.java, drawing.id).shapes }!!
        assertThat(back).containsExactly(Circle(3), Square(4))
        val type = jdbc.queryForObject(
            "select data_type from information_schema.columns where table_name = 'drawing' and column_name = 'shapes'", String::class.java,
        )
        assertThat(type).isEqualTo("jsonb")
        assertThat(jdbc.queryForObject("select shapes::text from drawing where title = 'poly'", String::class.java)).contains("\"type\": \"circle\"")
    }

    @Test
    fun `a string column without length is text`() {
        val type = jdbc.queryForObject(
            "select data_type from information_schema.columns where table_name = 'drawing' and column_name = 'title'", String::class.java,
        )
        assertThat(type).isEqualTo("text")
    }
}

package ru.spliterash.core.json

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EntityManager
import jakarta.persistence.Id
import jakarta.persistence.PersistenceContext
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.persistence.autoconfigure.EntityScan
import org.springframework.context.annotation.Import
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.spliterash.core.annotations.DomainErrorException
import java.util.UUID

/** Kotlin data class with a default value: reading old JSON without `count` needs the Jackson Kotlin module. */
data class Payload(val name: String, val count: Int = 7)

@Entity
@Table(name = "json_doc")
class JsonDoc(
    @Id var id: UUID = UUID.randomUUID(),
    @JdbcTypeCode(SqlTypes.JSON) @Column(columnDefinition = "jsonb") var payload: Payload = Payload("x"),
)

class NoMoneyException : DomainErrorException("Недостаточно средств")

@Service
class InsertService {
    @PersistenceContext
    lateinit var em: EntityManager

    @Transactional
    fun insert(name: String) = em.persist(JsonDoc(payload = Payload(name)))

    @Transactional
    fun insertThenFail(name: String) {
        em.persist(JsonDoc(payload = Payload(name)))
        em.flush()
        throw NoMoneyException()
    }
}

@SpringBootConfiguration
@EnableAutoConfiguration
@EntityScan(basePackageClasses = [JsonDoc::class])
@Import(InsertService::class)
class JsonTestApp

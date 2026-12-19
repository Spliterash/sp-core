package ru.spliterash.core.security.policy

import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.Id
import jakarta.persistence.ManyToOne
import org.hibernate.Hibernate
import org.hibernate.proxy.HibernateProxy
import java.time.Instant
import java.util.UUID

enum class TState { NEW, ACTIVE, BANNED }

/** The entity the conditions of the tests are written against; `parent` is a to-one reference to its own kind. */
@Entity(name = "TOwner")
class TOwner {
    @Id
    lateinit var id: UUID
    var name: String? = null
    var active: Boolean? = null
    var score: Int? = null
    var born: Instant? = null

    @Enumerated(EnumType.STRING)
    var state: TState? = null

    @ManyToOne(fetch = FetchType.LAZY)
    var parent: TOwner? = null
}

/** Reads the properties of [TOwner] the way the generated accessor reads an entity: by name, a proxy stays a proxy. */
object TAccessor : EntityAccessor {
    override fun read(type: String, entity: Any, field: String): Any? {
        val o = Hibernate.unproxy(entity) as TOwner
        return when (field) {
            "name" -> o.name
            "active" -> o.active
            "score" -> o.score
            "born" -> o.born
            "state" -> o.state
            "parent" -> o.parent
            "id" -> o.id
            else -> error(field)
        }
    }

    override fun idOf(entity: Any): UUID? = if (entity is HibernateProxy) entity.hibernateLazyInitializer.identifier as UUID else (entity as TOwner).id
}

/** Short constructors for condition trees. */
object C {
    fun path(vararg segments: String, type: ValueType = ValueType.STRING) = PathOperand(segments.toList(), segments.map { "TOwner" }, type)
    fun str(v: String?) = LiteralOperand(ValueType.STRING, v)
    fun int(v: Long) = LiteralOperand(ValueType.INT, v)
    fun bool(v: Boolean) = LiteralOperand(ValueType.BOOLEAN, v)
    fun enum(v: String) = LiteralOperand(ValueType.ENUM, v)
    fun cmp(op: CmpOp, l: Operand, r: Operand) = Cmp(op, l, r)
    val me = VarOperand(Variable.CURRENT_ACCOUNT_ID)
    val now = VarOperand(Variable.NOW)
}

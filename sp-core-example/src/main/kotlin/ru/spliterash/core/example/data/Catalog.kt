package ru.spliterash.core.example.data

import jakarta.persistence.Entity
import org.hibernate.envers.Audited
import jakarta.persistence.FetchType
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import ru.spliterash.core.data.entity.BaseEntity

@Entity
class Category : BaseEntity() {
    lateinit var name: String
}

/** A measurement with free-form dimensions in a `jsonb` column. */
@Entity
class Sale : BaseEntity() {
    var amount: Int = 0

    @JdbcTypeCode(SqlTypes.JSON)
    var dims: Map<String, String> = emptyMap()
}

/** A claim of a one-time bonus: the unique slot is the "only once" gate. */
@Entity
@Table(uniqueConstraints = [UniqueConstraint(columnNames = ["slot"])])
class BonusClaim : BaseEntity() {
    lateinit var slot: String
}

/** No `open`, no id, no timestamps: `BaseEntity` and the sp-core plugin provide them. */
@Entity
class Product : BaseEntity() {
    lateinit var title: String
    var price: Int = 0
    var stock: Int = 0
    var views: Int = 0

    /** An array of scalars is a column (`text[]`), not a collection of entities. */
    @JdbcTypeCode(SqlTypes.ARRAY)
    var tags: List<String> = emptyList()

    /** Relations point from the child to the parent only; the parent has no `List<Product>`. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    lateinit var category: Category
}

/** An entity whose changes are recorded: who, when and what changed can be read back, and a change can be undone. */
@Entity
@Audited
class Promo : BaseEntity() {
    lateinit var title: String
    var discount: Int = 0
}

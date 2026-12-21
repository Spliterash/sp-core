package ru.spliterash.core.example.data

import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.ManyToOne
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import ru.spliterash.core.data.entity.BaseEntity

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

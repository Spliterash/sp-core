package ru.spliterash.core.example.api

import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.ForeignKey
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.envers.Audited
import org.hibernate.type.SqlTypes
import ru.spliterash.core.annotations.Api
import ru.spliterash.core.annotations.ApiMutation
import ru.spliterash.core.annotations.Connection
import ru.spliterash.core.annotations.DbConstraint
import ru.spliterash.core.annotations.Input
import ru.spliterash.core.annotations.Searchable
import ru.spliterash.core.data.entity.BaseEntity

@Entity
@Audited
@Table(uniqueConstraints = [UniqueConstraint(name = "uq_product_category_name", columnNames = ["name"])])
@Api(mutations = [ApiMutation.CREATE, ApiMutation.UPDATE, ApiMutation.DELETE], bulk = true)
@Searchable(fields = ["name"])
@DbConstraint("ck_product_category_position", ["position"])
class ProductCategory : BaseEntity() {
    @Input
    lateinit var name: String

    @Input
    var position: Int = 0
}

/** Named `Product` in the API; the data example already owns the class `Product`. */
@Entity
@Api(name = "Product", mutations = [ApiMutation.CREATE, ApiMutation.UPDATE, ApiMutation.DELETE], bulk = true)
@Searchable(fields = ["title"])
@DbConstraint("ex_catalog_product_pack_price", ["pack", "price"])
class CatalogProduct : BaseEntity() {
    @Input
    lateinit var title: String

    @Input
    var price: Int = 0

    @Input
    @Connection("products")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(foreignKey = ForeignKey(name = "fk_catalog_product_category"))
    lateinit var category: ProductCategory

    @Input
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(foreignKey = ForeignKey(name = "fk_catalog_product_pack"))
    var pack: RewardPack? = null
}

@Entity
@Api(mutations = [ApiMutation.CREATE, ApiMutation.UPDATE, ApiMutation.DELETE])
class RewardPack : BaseEntity() {
    @Input
    lateinit var name: String

    @Input
    @JdbcTypeCode(SqlTypes.JSON)
    lateinit var content: List<ProductContent>
}

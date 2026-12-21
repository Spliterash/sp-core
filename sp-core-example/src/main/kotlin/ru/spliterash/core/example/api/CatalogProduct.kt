package ru.spliterash.core.example.api

import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.ManyToOne
import ru.spliterash.core.annotations.Api
import ru.spliterash.core.annotations.ApiMutation
import ru.spliterash.core.annotations.Connection
import ru.spliterash.core.annotations.DbConstraint
import ru.spliterash.core.annotations.Input
import ru.spliterash.core.annotations.Searchable
import ru.spliterash.core.data.entity.BaseEntity

/** Named `Product` in the API; the data example already owns the class `Product`. */
@Entity
@Api(name = "Product", mutations = [ApiMutation.CREATE, ApiMutation.UPDATE, ApiMutation.DELETE], bulk = true, subscribe = true)
@DbConstraint("ex_catalog_product_pack_price", ["pack", "price"])
class CatalogProduct : BaseEntity() {
    @Input
    @Searchable
    lateinit var title: String

    @Input
    var price: Int = 0

    @Input
    @Connection("products")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
        lateinit var category: ProductCategory

    @Input
    @ManyToOne(fetch = FetchType.LAZY)
        var pack: RewardPack? = null
}

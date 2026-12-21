package ru.spliterash.core.example.api

import jakarta.persistence.Entity
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import org.hibernate.envers.Audited
import ru.spliterash.core.annotations.Api
import ru.spliterash.core.annotations.ApiMutation
import ru.spliterash.core.annotations.DbConstraint
import ru.spliterash.core.annotations.Input
import ru.spliterash.core.annotations.Searchable
import ru.spliterash.core.data.entity.BaseEntity

@Entity
@Audited
@Table(uniqueConstraints = [UniqueConstraint(columnNames = ["name"])])
@Api(mutations = [ApiMutation.CREATE, ApiMutation.UPDATE, ApiMutation.DELETE], bulk = true, subscribe = true)
class ProductCategory : BaseEntity() {
    @Input
    @Searchable
    lateinit var name: String

    @Input
    @DbConstraint("ck_product_category_position")
    var position: Int = 0
}

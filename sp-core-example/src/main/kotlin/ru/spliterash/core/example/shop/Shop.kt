package ru.spliterash.core.example.shop

import jakarta.persistence.Entity
import ru.spliterash.core.annotations.Api
import ru.spliterash.core.annotations.ApiMutation
import ru.spliterash.core.annotations.Input
import ru.spliterash.core.annotations.Searchable
import ru.spliterash.core.data.entity.BaseEntity

/** A shop: CRUD, filters and the global search over its name. */
@Entity
@Api(mutations = [ApiMutation.CREATE, ApiMutation.UPDATE, ApiMutation.DELETE])
class Shop : BaseEntity() {
    @Input
    @Searchable
    lateinit var name: String

    @Input
    var open: Boolean = true
}

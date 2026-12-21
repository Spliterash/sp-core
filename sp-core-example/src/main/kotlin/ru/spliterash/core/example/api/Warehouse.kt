package ru.spliterash.core.example.api

import jakarta.persistence.Entity
import ru.spliterash.core.annotations.Api
import ru.spliterash.core.annotations.ApiMutation
import ru.spliterash.core.annotations.Input
import ru.spliterash.core.data.entity.BaseEntity

/** A target of the foreign keys of [Parcel]. */
@Entity
@Api(mutations = [ApiMutation.CREATE, ApiMutation.UPDATE, ApiMutation.DELETE])
class Warehouse : BaseEntity() {
    @Input
    lateinit var name: String
}

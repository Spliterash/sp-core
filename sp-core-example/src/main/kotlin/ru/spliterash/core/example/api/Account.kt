package ru.spliterash.core.example.api

import jakarta.persistence.Entity
import ru.spliterash.core.annotations.Api
import ru.spliterash.core.annotations.ApiMutation
import ru.spliterash.core.annotations.Input
import ru.spliterash.core.annotations.Restricted
import ru.spliterash.core.annotations.Searchable
import ru.spliterash.core.data.entity.BaseEntity

/** The id of an account is the `sub` of its token; `mail` is closed: it is read through `fields.mail.read`. */
@Entity
@Api(mutations = [ApiMutation.CREATE, ApiMutation.UPDATE], subscribe = true, principal = true)
class Account : BaseEntity() {
    @Input
    @Searchable
    lateinit var nickname: String

    @Input
    @Restricted
    @Searchable
    var mail: String? = null
}

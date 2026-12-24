package ru.spliterash.core.example.shop

import jakarta.persistence.Embedded
import jakarta.persistence.Entity
import org.hibernate.envers.Audited
import ru.spliterash.core.annotations.Api
import ru.spliterash.core.annotations.ApiMutation
import ru.spliterash.core.annotations.Input
import ru.spliterash.core.annotations.Templated
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.templates.TemplateLink

/** An item of a shop; the weapon and the lifetime of it are metas: optional, typed, at most once each. */
@Entity
@Audited
@Api(mutations = [ApiMutation.CREATE, ApiMutation.UPDATE, ApiMutation.DELETE, ApiMutation.RESTORE])
@Templated
class ShopItem : BaseEntity() {
    @Input
    lateinit var title: String

    @Embedded
    var templateLink = TemplateLink()
}

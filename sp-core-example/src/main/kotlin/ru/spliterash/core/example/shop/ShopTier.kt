package ru.spliterash.core.example.shop

import jakarta.persistence.Embedded
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.ManyToOne
import org.hibernate.envers.Audited
import org.hibernate.envers.RelationTargetAuditMode
import ru.spliterash.core.annotations.Api
import ru.spliterash.core.annotations.ApiMutation
import ru.spliterash.core.annotations.Input
import ru.spliterash.core.annotations.Templated
import ru.spliterash.core.data.entity.BaseEntity
import ru.spliterash.core.templates.TemplateLink

// region:shop-tier
/** A level of a shop: what the templates `ShopTierRepeat` and `ShopTierExpire` generate. */
@Entity
@Audited
@Api(mutations = [ApiMutation.CREATE, ApiMutation.UPDATE, ApiMutation.DELETE, ApiMutation.RESTORE], bulk = true)
@Templated
class ShopTier : BaseEntity() {
    @Input
    @Audited(targetAuditMode = RelationTargetAuditMode.NOT_AUDITED)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
        lateinit var shop: Shop

    @Input
    var level: Int = 0

    @Input
    var content: String = ""

    @Input
    var condition: String? = null

    @Embedded
    var templateLink = TemplateLink()
}
// endregion:shop-tier

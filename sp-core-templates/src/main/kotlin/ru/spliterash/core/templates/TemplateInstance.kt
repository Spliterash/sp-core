package ru.spliterash.core.templates

import jakarta.persistence.Column
import jakarta.persistence.DiscriminatorColumn
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Index
import jakarta.persistence.Inheritance
import jakarta.persistence.InheritanceType
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.envers.Audited
import org.hibernate.envers.NotAudited
import org.hibernate.type.SqlTypes
import ru.spliterash.core.data.entity.BaseEntity
import java.time.Instant

/**
 * An instance of a template: the parameters and the keys it excluded. The build writes one subclass per template (single table,
 * the column `template` tells them apart) that holds the typed `params`.
 */
@Entity
@Table(indexes = [Index(columnList = "template, status")])
@Inheritance(strategy = InheritanceType.SINGLE_TABLE)
@DiscriminatorColumn(name = "template", length = 128)
@Audited
abstract class TemplateInstance : BaseEntity() {
    /** The discriminator, to query by; [template] is the same value without a trip to the database. */
    @NotAudited
    @Column(name = "template", insertable = false, updatable = false)
    var templateColumn: String? = null

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    var status: TemplateStatus = TemplateStatus.NEVER_APPLIED

    var appliedAt: Instant? = null
    var appliedRevision: Int? = null

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false)
    var excludedKeys: List<String> = emptyList()

    abstract fun templateName(): String

    val template: String get() = templateName()

    abstract fun paramsValue(): Any

    abstract fun setParamsValue(value: Any)
}

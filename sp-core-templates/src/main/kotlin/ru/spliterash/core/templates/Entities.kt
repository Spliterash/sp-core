package ru.spliterash.core.templates

import jakarta.persistence.Column
import jakarta.persistence.DiscriminatorColumn
import jakarta.persistence.Embeddable
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.ForeignKey
import jakarta.persistence.Index
import jakarta.persistence.Inheritance
import jakarta.persistence.InheritanceType
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.envers.Audited
import org.hibernate.envers.NotAudited
import org.hibernate.type.SqlTypes
import ru.spliterash.core.data.entity.BaseEntity
import java.time.Instant

/** Whether the data of an instance is behind its template: `STALE` after a change of the parameters, the settings or the revision. */
enum class TemplateStatus { NEVER_APPLIED, UP_TO_DATE, STALE }

/** What happens to the generated entities when their instance is deleted. */
enum class TemplateDeleteMode { UNLINK, DELETE_GENERATED }

/**
 * An instance of a template: the parameters and the keys it excluded. The build writes one subclass per template (single table,
 * the column `template` tells them apart) that holds the typed `params`.
 */
@Entity
@Table(name = "template_instance", indexes = [Index(name = "template_instance_template_idx", columnList = "template, status")])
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

/** The settings of a template, one row per template: edited without a deploy. */
@Entity
@Table(name = "template_settings", uniqueConstraints = [UniqueConstraint(name = "template_settings_template_uq", columnNames = ["template"])])
@Inheritance(strategy = InheritanceType.SINGLE_TABLE)
@DiscriminatorColumn(name = "template", length = 128)
@Audited
abstract class TemplateSettings : BaseEntity() {
    @NotAudited
    @Column(name = "template", insertable = false, updatable = false)
    var templateColumn: String? = null

    abstract fun templateName(): String

    val template: String get() = templateName()

    abstract fun settingsValue(): Any

    abstract fun setSettingsValue(value: Any)
}

/**
 * The link of a generated entity with its template, stored in the columns of the entity: the instance, the key of the node and the
 * names of the fields a person changed. Declare it `@Embedded var templateLink = TemplateLink()`.
 */
@Embeddable
class TemplateLink {
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "template_instance_id", foreignKey = ForeignKey(name = "fk_template_link_instance"))
    var instance: TemplateInstance? = null

    @Column(name = "template_key", length = 255)
    var key: String? = null

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "template_overrides", nullable = false)
    var overrides: List<String> = emptyList()
}

package ru.spliterash.core.templates

import jakarta.persistence.Column
import jakarta.persistence.DiscriminatorColumn
import jakarta.persistence.Entity
import jakarta.persistence.Inheritance
import jakarta.persistence.InheritanceType
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import org.hibernate.envers.Audited
import org.hibernate.envers.NotAudited
import ru.spliterash.core.data.entity.BaseEntity

/** The settings of a template, one row per template: edited without a deploy. */
@Entity
@Table(uniqueConstraints = [UniqueConstraint(columnNames = ["template"])])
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

package ru.spliterash.core.templates

import jakarta.persistence.Column
import jakarta.persistence.Embeddable
import jakarta.persistence.FetchType
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes

/**
 * The link of a generated entity with its template, stored in the columns of the entity: the instance, the key of the node and the
 * names of the fields a person changed. Declare it `@Embedded var templateLink = TemplateLink()`.
 */
@Embeddable
class TemplateLink {
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "template_instance_id")
    var instance: TemplateInstance? = null

    @Column(name = "template_key", length = 255)
    var key: String? = null

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "template_overrides", nullable = false)
    var overrides: List<String> = emptyList()
}

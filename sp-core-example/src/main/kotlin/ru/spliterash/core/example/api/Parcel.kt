package ru.spliterash.core.example.api

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.Index
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import ru.spliterash.core.annotations.Api
import ru.spliterash.core.annotations.ApiMutation
import ru.spliterash.core.annotations.Filterable
import ru.spliterash.core.annotations.Input
import ru.spliterash.core.data.entity.BaseEntity

/** No table, foreign key, unique constraint or index of this entity has a name: the naming strategy of sp-core gives them all. */
@Entity
@Api(mutations = [ApiMutation.CREATE, ApiMutation.UPDATE, ApiMutation.DELETE])
@Table(
    uniqueConstraints = [UniqueConstraint(columnNames = ["region", "code"])],
    indexes = [Index(columnList = "region, label", unique = true), Index(columnList = "label")],
)
class Parcel : BaseEntity() {
    @Input
    lateinit var region: String

    @Input
    lateinit var code: String

    @Input
    lateinit var label: String

    @Input
    @Column(unique = true)
    lateinit var barcode: String

    @Input
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    lateinit var warehouse: Warehouse

    @Input
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(unique = true)
    var spare: Warehouse? = null

    @Input
    @Filterable
    @JdbcTypeCode(SqlTypes.JSON)
    var marks: List<ParcelMark> = emptyList()
}

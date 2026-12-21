package ru.spliterash.core.data.entity

import org.hibernate.boot.model.naming.ImplicitForeignKeyNameSource
import org.hibernate.boot.model.naming.ImplicitIndexNameSource
import org.hibernate.boot.model.naming.ImplicitNamingStrategyJpaCompliantImpl
import org.hibernate.boot.model.naming.ImplicitUniqueKeyNameSource
import org.hibernate.boot.model.naming.Identifier
import ru.spliterash.core.annotations.ConstraintNames

/**
 * Names the foreign keys, unique constraints and indexes that the model leaves unnamed as `fk_`/`uq_`/`idx_` + table + columns
 * ([ConstraintNames]), so an entity never needs a `name = "…"` for them and the KSP constraint catalog knows the name in advance.
 */
class SpCoreImplicitNamingStrategy : ImplicitNamingStrategyJpaCompliantImpl() {
    override fun determineForeignKeyName(source: ImplicitForeignKeyNameSource): Identifier =
        Identifier.toIdentifier(ConstraintNames.foreignKey(source.tableName.text, source.columnNames.map { it.text }))

    override fun determineUniqueKeyName(source: ImplicitUniqueKeyNameSource): Identifier =
        Identifier.toIdentifier(ConstraintNames.uniqueKey(source.tableName.text, source.columnNames.map { it.text }))

    override fun determineIndexName(source: ImplicitIndexNameSource): Identifier =
        Identifier.toIdentifier(ConstraintNames.index(source.tableName.text, source.columnNames.map { it.text }))
}

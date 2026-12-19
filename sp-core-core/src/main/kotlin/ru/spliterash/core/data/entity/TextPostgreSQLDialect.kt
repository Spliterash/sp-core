package ru.spliterash.core.data.entity

import org.hibernate.dialect.PostgreSQLDialect
import org.hibernate.type.SqlTypes

/** PostgreSQL dialect that stores every string as `text`: no length limits, no `varchar(255)` surprises in migrations. */
class TextPostgreSQLDialect : PostgreSQLDialect() {
    override fun columnType(sqlTypeCode: Int): String =
        if (sqlTypeCode == SqlTypes.VARCHAR) "text" else super.columnType(sqlTypeCode)
}

package ru.spliterash.core.data.read

import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource
import javax.sql.DataSource

/** Picks the pool for a read-only connection: the primary when forced or when the policy asks for it, else the replica. */
class StickyRoutingDataSource(
    primary: DataSource,
    replica: DataSource,
    private val policy: () -> StickyPrimaryPolicy,
) : AbstractRoutingDataSource() {
    init {
        setTargetDataSources(mapOf<Any, Any>(true to primary, false to replica))
        setDefaultTargetDataSource(primary)
        afterPropertiesSet()
    }

    override fun determineCurrentLookupKey(): Any = PrimaryHint.active || policy().mustUsePrimary()
}

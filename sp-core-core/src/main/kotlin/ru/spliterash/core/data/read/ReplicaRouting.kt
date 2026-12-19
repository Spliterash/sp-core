package ru.spliterash.core.data.read

import com.zaxxer.hikari.HikariDataSource
import org.springframework.beans.factory.BeanFactory
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.core.env.Environment
import org.springframework.jdbc.datasource.LazyConnectionDataSourceProxy
import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource
import ru.spliterash.core.data.config.SpCoreProperties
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

/**
 * Wraps the application's `DataSource` when `sp-core.datasource.replica.url` is set: the connection is taken lazily and,
 * for a read-only transaction, from [StickyRoutingDataSource]. Writes, Flyway and db-scheduler keep using the primary.
 */
class ReplicaDataSourcePostProcessor(
    environment: Environment,
    private val beanFactory: BeanFactory,
) : BeanPostProcessor {
    // Bound from the environment: a post processor is created too early to take the settings bean.
    private val replica = Binder.get(environment).bind("sp-core.datasource.replica", SpCoreProperties.Replica::class.java).get()

    override fun postProcessAfterInitialization(bean: Any, beanName: String): Any {
        if (bean !is DataSource || bean is LazyConnectionDataSourceProxy || beanName != PRIMARY_BEAN) return bean
        val pool = HikariDataSource().apply {
            poolName = "sp-core-replica"
            jdbcUrl = replica.url
            username = replica.username
            password = replica.password
            isReadOnly = true
        }
        val routing = StickyRoutingDataSource(bean, pool) { beanFactory.getBean(StickyPrimaryPolicy::class.java) }
        return LazyConnectionDataSourceProxy(bean).apply { setReadOnlyDataSource(routing) }
    }

    private companion object {
        const val PRIMARY_BEAN = "dataSource"
    }
}

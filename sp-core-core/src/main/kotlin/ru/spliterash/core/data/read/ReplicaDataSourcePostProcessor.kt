package ru.spliterash.core.data.read

import com.zaxxer.hikari.HikariDataSource
import org.springframework.beans.factory.BeanFactory
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.core.env.Environment
import org.springframework.jdbc.datasource.LazyConnectionDataSourceProxy
import ru.spliterash.core.data.config.SpCoreProperties
import javax.sql.DataSource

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

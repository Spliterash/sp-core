package ru.spliterash.core.data.query

import org.hibernate.resource.jdbc.spi.StatementInspector
import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.persistence.autoconfigure.EntityScan
import org.springframework.context.annotation.Bean
import ru.spliterash.core.data.query.model.Folder
import ru.spliterash.core.test.MutableClock
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

/** Every SQL statement Hibernate sends in the test JVM, to assert how many a query needs. */
object SqlLog {
    val statements = CopyOnWriteArrayList<String>()

    fun <T> during(block: () -> T): Pair<T, List<String>> {
        statements.clear()
        val result = block()
        return result to statements.toList()
    }
}

class SqlLogInspector : StatementInspector {
    override fun inspect(sql: String): String = sql.also { SqlLog.statements += it }
}

@SpringBootConfiguration
@EnableAutoConfiguration
@EntityScan(basePackageClasses = [Folder::class])
class QueryApp {
    @Bean
    fun clock() = MutableClock(Instant.parse("2026-01-01T00:00:00Z"))
}

const val QUERY_PROPERTIES = "spring.jpa.properties.hibernate.session_factory.statement_inspector=ru.spliterash.core.data.query.SqlLogInspector"

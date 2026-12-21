package ru.spliterash.core.test

import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtensionContext
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.test.context.junit.jupiter.SpringExtension
import ru.spliterash.core.data.seed.SpCoreSeed
import javax.sql.DataSource

/** Empties the tables and runs the seeds before each test, and sets the clock back. */
class SpCoreTestExtension : BeforeEachCallback {
    override fun beforeEach(context: ExtensionContext) {
        val spring: ConfigurableApplicationContext = SpringExtension.getApplicationContext(context) as ConfigurableApplicationContext
        PostgresServer.truncateAll(spring.getBean(DataSource::class.java))
        spring.getBeanProvider(MutableClock::class.java).ifAvailable?.reset()
        spring.getBeansOfType(SpCoreSeed::class.java).values.forEach { it.seed() }
    }
}

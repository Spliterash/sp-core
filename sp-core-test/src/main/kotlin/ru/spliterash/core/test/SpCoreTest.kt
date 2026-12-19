package ru.spliterash.core.test

import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.ExtensionContext
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.core.annotation.AliasFor
import org.springframework.core.annotation.MergedAnnotations
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.ContextConfigurationAttributes
import org.springframework.test.context.ContextCustomizer
import org.springframework.test.context.ContextCustomizerFactory
import org.springframework.test.context.MergedContextConfiguration
import org.springframework.test.context.junit.jupiter.SpringExtension
import ru.spliterash.core.data.seed.SpCoreSeed
import javax.sql.DataSource
import kotlin.reflect.KClass

/**
 * One annotation for a test of an application on sp-core: the Spring context runs on PostgreSQL 17 (one Testcontainers
 * container for the whole JVM, a database of its own for every context), the profile is `test`, the clock is a [MutableClock]
 * and the scheduler runs only when the test calls [ScheduledTasks.runDue]. Before every test the tables of `public` and
 * `history` (but not Flyway's) are emptied and the [SpCoreSeed] beans run again.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
@java.lang.annotation.Inherited
@SpringBootTest
@ActiveProfiles("test")
@ExtendWith(SpCoreTestExtension::class)
@org.springframework.context.annotation.Import(SpCoreTestConfiguration::class)
annotation class SpCoreTest(
    @get:AliasFor(annotation = SpringBootTest::class, attribute = "classes") val classes: Array<KClass<*>> = [],
    @get:AliasFor(annotation = SpringBootTest::class, attribute = "properties") val properties: Array<String> = [],
    @get:AliasFor(annotation = SpringBootTest::class, attribute = "webEnvironment") val webEnvironment: SpringBootTest.WebEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
)

/** Empties the tables and runs the seeds before each test, and sets the clock back. */
class SpCoreTestExtension : BeforeEachCallback {
    override fun beforeEach(context: ExtensionContext) {
        val spring: ConfigurableApplicationContext = SpringExtension.getApplicationContext(context) as ConfigurableApplicationContext
        PostgresServer.truncateAll(spring.getBean(DataSource::class.java))
        spring.getBeanProvider(MutableClock::class.java).ifAvailable?.reset()
        spring.getBeansOfType(SpCoreSeed::class.java).values.forEach { it.seed() }
    }
}

/** Points the datasource at a new database of the shared container and pauses the scheduler. */
internal class SpCoreTestContextCustomizerFactory : ContextCustomizerFactory {
    override fun createContextCustomizer(testClass: Class<*>, configAttributes: MutableList<ContextConfigurationAttributes>): ContextCustomizer? =
        if (MergedAnnotations.from(testClass, MergedAnnotations.SearchStrategy.TYPE_HIERARCHY).isPresent(SpCoreTest::class.java)) Customizer else null

    private object Customizer : ContextCustomizer {
        override fun customizeContext(context: ConfigurableApplicationContext, mergedConfig: MergedContextConfiguration) {
            val url = PostgresServer.newDatabase()
            org.springframework.boot.test.util.TestPropertyValues.of(
                "spring.datasource.url=$url",
                "spring.datasource.username=${PostgresServer.container.username}",
                "spring.datasource.password=${PostgresServer.container.password}",
                "sp-core.test.outbox-manual=true",
            ).applyTo(context)
        }
    }
}

/** The beans every [SpCoreTest] context gets. */
@org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
class SpCoreTestConfiguration {
    @org.springframework.context.annotation.Bean
    @org.springframework.context.annotation.Primary
    fun spCoreMutableClock(): MutableClock = MutableClock()
}

package ru.spliterash.core.test

import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.core.annotation.AliasFor
import org.springframework.test.context.ActiveProfiles
import ru.spliterash.core.data.seed.SpCoreSeed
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

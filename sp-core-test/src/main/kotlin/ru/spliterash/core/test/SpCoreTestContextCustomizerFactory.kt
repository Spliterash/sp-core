package ru.spliterash.core.test

import org.springframework.context.ConfigurableApplicationContext
import org.springframework.core.annotation.MergedAnnotations
import org.springframework.test.context.ContextConfigurationAttributes
import org.springframework.test.context.ContextCustomizer
import org.springframework.test.context.ContextCustomizerFactory
import org.springframework.test.context.MergedContextConfiguration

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

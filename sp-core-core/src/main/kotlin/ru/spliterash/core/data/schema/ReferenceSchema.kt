package ru.spliterash.core.data.schema

import jakarta.persistence.Converter
import jakarta.persistence.Embeddable
import jakarta.persistence.Entity
import jakarta.persistence.MappedSuperclass
import org.hibernate.boot.MetadataSources
import org.hibernate.boot.registry.StandardServiceRegistryBuilder
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.orm.jpa.hibernate.SpringBeanContainer
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider
import org.springframework.core.io.support.PathMatchingResourcePatternResolver
import org.springframework.core.type.filter.AnnotationTypeFilter
import ru.spliterash.core.data.audit.SpCoreRevision
import ru.spliterash.core.data.config.SpCoreHibernateSettings
import java.sql.DriverManager
import java.time.Clock

/**
 * Builds the schema the application expects into an empty database: static "before" SQL, the DDL of the entity model with
 * the application's own Hibernate settings, the `(id, rev)` index of every audit table, and the static "after" SQL.
 *
 * Static SQL is read from the classpath: the `.sql` files of `META-INF/sp-core/static/before|after` in sp-core first, then
 * those of `db/static/before|after` in the application, each in file name order. It is where extensions, sequences, partial,
 * GIN and `EXCLUDE` indexes and `scheduled_tasks` live: the model cannot express them.
 */
object ReferenceSchema {
    fun build(url: String, user: String, password: String, basePackages: List<String>) {
        runScripts(url, user, password, "before")
        createModel(url, user, password, basePackages)
        DriverManager.getConnection(url, user, password).use { connection ->
            val audit = connection.createStatement().use { statement ->
                statement.executeQuery("SELECT table_name FROM information_schema.tables WHERE table_schema = 'history' AND table_name LIKE '%\\_aud'").use { rs ->
                    generateSequence { if (rs.next()) rs.getString(1) else null }.toList()
                }
            }
            // Envers does not index audit tables, but history is always read by record id.
            audit.forEach { table -> connection.createStatement().use { it.execute("CREATE INDEX \"${table}_id_rev_idx\" ON history.\"$table\" (id, rev)") } }
        }
        runScripts(url, user, password, "after")
    }

    private fun createModel(url: String, user: String, password: String, basePackages: List<String>) {
        val beans = AnnotationConfigApplicationContext().apply { beanFactory.registerSingleton("clock", Clock.systemUTC()); refresh() }
        val registry = StandardServiceRegistryBuilder()
            .applySetting("hibernate.connection.url", url)
            .applySetting("hibernate.connection.username", user)
            .applySetting("hibernate.connection.password", password)
            .applySetting("hibernate.dialect", SpCoreHibernateSettings.DIALECT)
            .applySetting("hibernate.physical_naming_strategy", SpCoreHibernateSettings.NAMING)
            .applySetting("hibernate.hbm2ddl.auto", "create")
            // Listeners are Spring-created in the application; here a bare context with the clock is enough, none of them runs.
            .applySetting("hibernate.resource.beans.container", SpringBeanContainer(beans.beanFactory))
            .applySetting("hibernate.hbm2ddl.create_namespaces", "true")
            .apply { SpCoreHibernateSettings.SCHEMA.forEach { (key, value) -> applySetting(key, value) } }
            .build()
        try {
            val sources = MetadataSources(registry)
            (entityClasses(basePackages) + SpCoreRevision::class.java.name).distinct().forEach(sources::addAnnotatedClassName)
            // The session factory creates the schema on start-up (with Envers), exactly as the DataTest base does.
            sources.buildMetadata().buildSessionFactory().close()
        } finally {
            StandardServiceRegistryBuilder.destroy(registry)
            beans.close()
        }
    }

    private fun entityClasses(basePackages: List<String>): List<String> {
        val scanner = ClassPathScanningCandidateComponentProvider(false).apply {
            listOf(Entity::class.java, MappedSuperclass::class.java, Embeddable::class.java, Converter::class.java).forEach { addIncludeFilter(AnnotationTypeFilter(it)) }
        }
        return basePackages.flatMap { pkg -> scanner.findCandidateComponents(pkg).mapNotNull { it.beanClassName } }
    }

    private fun runScripts(url: String, user: String, password: String, phase: String) {
        val resolver = PathMatchingResourcePatternResolver()
        val scripts = listOf("classpath*:META-INF/sp-core/static/$phase/*.sql", "classpath*:db/static/$phase/*.sql")
            .flatMap { pattern -> resolver.getResources(pattern).sortedBy { it.filename } }
        if (scripts.isEmpty()) return
        DriverManager.getConnection(url, user, password).use { connection ->
            scripts.forEach { script -> connection.createStatement().use { it.execute(script.inputStream.readBytes().decodeToString()) } }
        }
    }
}

/** `java ... ReferenceSchemaMain --url U --user X --password Y --packages a.b,c.d`: how the Gradle migration tasks run [ReferenceSchema]. */
object ReferenceSchemaMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val options = args.toList().chunked(2).associate { (key, value) -> key.removePrefix("--") to value }
        fun option(name: String) = options[name] ?: error("missing --$name")
        ReferenceSchema.build(option("url"), option("user"), option("password"), option("packages").split(',').filter { it.isNotBlank() })
    }
}

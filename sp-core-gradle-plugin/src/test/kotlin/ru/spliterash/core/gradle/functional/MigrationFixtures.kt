package ru.spliterash.core.gradle.functional

/**
 * An application whose "model" is a SQL file on its classpath: the stand-in `ReferenceSchemaMain` of sp-core-core just runs it,
 * so these tests exercise the Gradle side (Docker databases, Flyway, pg-schema-diff, the files) and not Hibernate.
 */
internal fun migrationProject(referenceSql: String): TestProject = TestProject().settings()
    .file("build.gradle.kts", """
        plugins { id("io.github.spliterash.spcore.application") }
        dependencies { runtimeOnly("org.postgresql:postgresql:42.7.15") }
        spCore { migrations { basePackages.add("app") } }
    """)
    .file("src/main/resources/graphql/schema.graphqls", "type Query { _empty: Boolean }")
    .file("src/main/kotlin/ru/spliterash/core/data/schema/ReferenceSchemaMain.kt", """
        package ru.spliterash.core.data.schema
        import java.sql.DriverManager
        object ReferenceSchemaMain {
            @JvmStatic fun main(args: Array<String>) {
                val options = args.toList().chunked(2).associate { (k, v) -> k to v }
                val sql = ReferenceSchemaMain::class.java.getResource("/reference.sql")!!.readText()
                DriverManager.getConnection(options["--url"], options["--user"], options["--password"]).use { it.createStatement().execute(sql) }
            }
        }
    """)
    .also { setReference(it, referenceSql) }

internal fun setReference(project: TestProject, sql: String) {
    project.file("src/main/resources/reference.sql", sql)
}

internal const val ITEM_TABLE = """
    CREATE SCHEMA history;
    CREATE TABLE public.item (id uuid PRIMARY KEY, name text NOT NULL);
"""

internal const val ITEM_WITH_PRICE = """
    CREATE SCHEMA history;
    CREATE TABLE public.item (id uuid PRIMARY KEY, name text NOT NULL, price integer);
"""

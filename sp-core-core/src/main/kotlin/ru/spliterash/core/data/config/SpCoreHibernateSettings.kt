package ru.spliterash.core.data.config

/**
 * The Hibernate settings that decide what the database schema looks like. The running application and the reference
 * schema builder of the migration pipeline both use them, so the two can never disagree.
 */
object SpCoreHibernateSettings {
    const val DIALECT = "ru.spliterash.core.data.entity.TextPostgreSQLDialect"
    const val IMPLICIT_NAMING = "ru.spliterash.core.data.entity.SpCoreImplicitNamingStrategy"
    const val NAMING = "ru.spliterash.core.data.entity.SnakeCaseNamingStrategy"

    /** Plain Hibernate keys (without any Spring prefix). */
    val SCHEMA: Map<String, String> = mapOf(
        "hibernate.globally_quoted_identifiers" to "true",
        "org.hibernate.envers.default_schema" to "history",
        "org.hibernate.envers.audit_table_suffix" to "_aud",
        "org.hibernate.envers.store_data_at_delete" to "true",
        "org.hibernate.envers.global_with_modified_flag" to "true",
        "org.hibernate.envers.do_not_audit_optimistic_locking_field" to "false",
    )
}

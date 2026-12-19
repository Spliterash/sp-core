package ru.spliterash.core.data.migration

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.jdbc.core.JdbcTemplate
import ru.spliterash.core.data.schema.ReferenceSchema
import ru.spliterash.core.test.PostgresServer

class ReferenceSchemaTest {
    private val url = PostgresServer.newDatabase()
    private val jdbc by lazy { JdbcTemplate(DriverManagerDataSource(url, PostgresServer.container.username, PostgresServer.container.password)) }

    private fun indexes(table: String): List<String> = jdbc.queryForList("select indexdef from pg_indexes where tablename = ?", String::class.java, table).filterNotNull()

    init {
        ReferenceSchema.build(
            url, PostgresServer.container.username, PostgresServer.container.password,
            listOf("ru.spliterash.core.data.migration.model", "ru.spliterash.core.data.audit.model"),
        )
    }

    @Test
    fun `the schema has the model tables, the audit tables and the revision table`() {
        val tables = jdbc.queryForList("select table_schema || '.' || table_name from information_schema.tables where table_schema in ('public', 'history')", String::class.java)

        assertThat(tables).contains("public.gadget", "public.doc", "history.revinfo", "history.doc_aud")
        assertThat(tables).doesNotContain("history.gadget_aud")
    }

    @Test
    fun `every audit table has the id and revision index, and the revision table the change group index`() {
        assertThat(indexes("doc_aud")).anyMatch { it.contains("(id, rev)") }
        assertThat(indexes("revinfo")).anyMatch { it.contains("change_group_id") }
    }

    @Test
    fun `static sql of sp-core and of the project is in the schema`() {
        val extensions: List<String?> = jdbc.queryForList("select extname from pg_extension", String::class.java)

        assertThat(extensions).contains("pg_trgm", "btree_gist")
        assertThat(jdbc.queryForObject("select to_regclass('public.scheduled_tasks') is not null", Boolean::class.java)).isTrue()
        assertThat(indexes("gadget")).anyMatch { it.contains("gadget_name_active_idx") && it.contains("WHERE") }
    }
}

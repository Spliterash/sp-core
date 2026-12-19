package ru.spliterash.core.gradle.migration

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.util.concurrent.atomic.AtomicInteger

/**
 * PoC of the migration pipeline on a schema shaped like ours (docs/adr/0001-pg-schema-diff.md): what pg-schema-diff
 * plans for the objects sp-core produces, and where it needs help.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PgSchemaDiffPocTest {
    private val lab = PostgresLab(System.getProperty("spcore.postgres.image"))
    private val counter = AtomicInteger()
    private val schema = PgSchemaDiffPocTest::class.java.getResource("/poc/schema.sql")!!.readText()

    @AfterAll
    fun stop() = lab.close()

    /** Databases `from` (the migrated side) and `to` (the reference side) plus the scratch one; [from] and [to] are SQL scripts. */
    private inner class Pair(from: String, to: String) {
        private val n = counter.incrementAndGet()
        val from = "from_$n"
        val to = "to_$n"
        val temp = "tmp_$n"

        init {
            listOf(this.from, this.to, temp).forEach(lab::createDatabase)
            if (from.isNotBlank()) lab.execute(this.from, from)
            lab.execute(this.to, to)
        }

        fun plan(vararg extra: String): PlanResult = lab.plan(from, to, temp, extra.toList())

        /** The plan as the pipeline uses it: exclusion constraints repaired. */
        fun repairedPlan(): String {
            val raw = plan()
            assertEquals(0, raw.exitCode, raw.error)
            return ExclusionConstraints.repair(raw.sql, ExclusionConstraints.read(lab, from), ExclusionConstraints.read(lab, to))
        }

        fun applyAndAssertEmpty(sql: String) {
            lab.execute(from, sql)
            val again = plan()
            assertEquals(0, again.exitCode, again.error)
            assertEquals("", again.sql, "plan after applying must be empty")
            assertEquals(ExclusionConstraints.read(lab, to), ExclusionConstraints.read(lab, from))
        }
    }

    @Test
    fun `identical schemas give an empty plan`() {
        val plan = Pair(schema, schema).plan()
        assertEquals(0, plan.exitCode, plan.error)
        assertEquals("", plan.sql)
        // The plan above built the pinned image; the flags the pipeline relies on must be in its help.
        val help = ProcessBuilder("docker", "run", "--rm", "spcore/pg-schema-diff:v1.0.10", "plan", "--help").redirectErrorStream(true).start()
            .let { p -> p.inputStream.bufferedReader().readText().also { p.waitFor() } }
        listOf("--from-dsn", "--to-dsn", "--include-schema", "--no-concurrent-index-ops", "--temp-db-dsn", "--output-format").forEach {
            assertTrue(it in help, "$it missing from: $help")
        }
    }

    @Test
    fun `new column, partial index, jsonb default and history column are planned and then converge`() {
        val change = """
            ALTER TABLE "public"."account" ADD COLUMN "price" integer;
            CREATE UNIQUE INDEX "account_admin_uq" ON "public"."account" ("kind") WHERE "deleted_at" IS NULL AND "kind" = 'ADMIN';
            ALTER TABLE "public"."account" ALTER COLUMN "settings" SET DEFAULT '{"a": 1}'::jsonb;
            ALTER TABLE "history"."account_aud" ADD COLUMN "price" integer, ADD COLUMN "price_mod" boolean;
        """.trimIndent()
        val pair = Pair(schema, schema + change)
        val plan = pair.plan()
        assertEquals(0, plan.exitCode, plan.error)
        assertTrue("ALTER TABLE \"public\".\"account\" ADD COLUMN \"price\" integer" in plan.sql, plan.sql)
        assertTrue("ALTER TABLE \"history\".\"account_aud\" ADD COLUMN \"price\" integer" in plan.sql, plan.sql)
        assertTrue("CREATE UNIQUE INDEX account_admin_uq ON public.account USING btree (kind) WHERE" in plan.sql, plan.sql)
        assertTrue("SET DEFAULT '{\"a\": 1}'::jsonb" in plan.sql, plan.sql)
        assertFalse("CONCURRENTLY" in plan.sql, "migrations run in the Flyway transaction")
        assertFalse(Regex("GRANT|REVOKE").containsMatchIn(plan.sql), plan.sql)
        pair.applyAndAssertEmpty(plan.sql)
    }

    @Test
    fun `new exclusion constraint is planned as a plain index and must be repaired`() {
        val pair = Pair(schema, schema + """ALTER TABLE "public"."room_booking" ADD CONSTRAINT "room_booking_second" EXCLUDE USING gist ("room_id" WITH =, "period" WITH &&) WHERE ("id" IS NOT NULL);""")
        val raw = pair.plan()
        assertEquals(0, raw.exitCode, raw.error)
        assertTrue("CREATE INDEX room_booking_second ON public.room_booking USING gist" in raw.sql, "pg-schema-diff sees only the backing index: " + raw.sql)
        assertFalse("EXCLUDE" in raw.sql, raw.sql)

        val repaired = pair.repairedPlan()
        assertTrue("ALTER TABLE \"public\".\"room_booking\" ADD CONSTRAINT \"room_booking_second\" EXCLUDE USING gist" in repaired, repaired)
        assertFalse("CREATE INDEX room_booking_second" in repaired, repaired)
        pair.applyAndAssertEmpty(repaired)
    }

    @Test
    fun `removed exclusion constraint is planned as DROP INDEX and must be repaired`() {
        val pair = Pair(schema, schema.replace("ALTER TABLE \"public\".\"room_booking\" ADD CONSTRAINT \"room_booking_no_overlap\"\n    EXCLUDE USING gist (\"room_id\" WITH =, \"period\" WITH &&);", ""))
        val raw = pair.plan()
        assertTrue("DROP INDEX \"public\".\"room_booking_no_overlap\"" in raw.sql, raw.sql)
        // PostgreSQL refuses to drop an index that backs a constraint, so the raw plan cannot be applied.
        assertThrows(Exception::class.java) { lab.execute(pair.from, raw.sql) }

        val repaired = pair.repairedPlan()
        assertTrue("ALTER TABLE \"public\".\"room_booking\" DROP CONSTRAINT \"room_booking_no_overlap\"" in repaired, repaired)
        pair.applyAndAssertEmpty(repaired)
    }

    @Test
    fun `changed exclusion definition is detected by pg_get_constraintdef`() {
        val changed = schema.replace("EXCLUDE USING gist (\"room_id\" WITH =, \"period\" WITH &&)", "EXCLUDE USING gist (\"room_id\" WITH =, \"period\" WITH &&) WHERE (\"id\" IS NOT NULL)")
        val pair = Pair(schema, changed)
        val from = ExclusionConstraints.read(lab, pair.from)
        val to = ExclusionConstraints.read(lab, pair.to)
        assertEquals(1, ExclusionConstraints.changed(from, to).size)
        assertThrows(org.gradle.api.GradleException::class.java) { ExclusionConstraints.repair(pair.plan().sql, from, to) }
    }

    @Test
    fun `the whole schema from an empty database repairs into a baseline that converges`() {
        val pair = Pair("", schema)
        val repaired = pair.repairedPlan()
        assertTrue("CREATE TABLE \"public\".\"account\"" in repaired, repaired)
        assertTrue("ADD CONSTRAINT \"room_booking_no_overlap\" EXCLUDE USING gist" in repaired, repaired)
        assertFalse(Regex("GRANT|REVOKE").containsMatchIn(repaired), repaired)
        // Report what the baseline does with extensions and schemas; the ADR relies on it.
        println("BASELINE-HEAD: " + repaired.lines().filter { it.startsWith("CREATE EXTENSION") || it.startsWith("CREATE SCHEMA") }.joinToString(" | "))
        pair.applyAndAssertEmpty(repaired)
    }

    @Test
    fun `plan validation rejects a varchar column with an IN check even for identical schemas`() {
        val varchar = schema.replace("\"kind\" text NOT NULL", "\"kind\" varchar(255) NOT NULL")
        assertTrue("varchar(255) NOT NULL CHECK" in varchar)
        val pair = Pair(varchar, varchar)
        val plan = pair.plan()
        assertTrue(plan.exitCode != 0 && "validating plan failed" in plan.error, "exit=${plan.exitCode} ${plan.error}")
        // Strings are `text` here (TextPostgreSQLDialect), so the pipeline never hits this; the flag is the escape hatch.
        val unvalidated = pair.plan("--disable-plan-validation")
        assertEquals(0, unvalidated.exitCode, unvalidated.error)
        assertEquals("", unvalidated.sql)
    }
}

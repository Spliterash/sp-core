package ru.spliterash.core.data.audit

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import ru.spliterash.core.test.MutableClock
import java.time.Duration
import java.time.Instant
import java.util.UUID

@SpringBootTest(classes = [AuditApp::class])
class RevisionTest : AuditTest() {
    @Autowired lateinit var clock: MutableClock

    private fun revisions() = jdbc.queryForList("select * from history.revinfo order by rev")

    @Suppress("UNCHECKED_CAST")
    private fun types(row: Map<String, Any?>) = ((row["entity_types"] as java.sql.Array).array as Array<String>).toList()

    @Test
    fun `a revision has the author, the request, a new group, the entity types and the clock time`() {
        val user = UUID.randomUUID()
        actor.author = user
        actor.request = "request-42"
        clock.set(Instant.parse("2026-05-05T10:00:00Z"))

        newDoc("first")

        val revision = revisions().single()
        assertThat(revision["author_id"]).isEqualTo(user)
        assertThat(revision["request_id"]).isEqualTo("request-42")
        assertThat(revision["change_group_id"]).isNotNull()
        assertThat(types(revision)).containsExactly("Doc")
        assertThat((revision["occurred_at"] as java.sql.Timestamp).toInstant()).isEqualTo(Instant.parse("2026-05-05T10:00:00Z"))
    }

    @Test
    fun `a system action has no author, and every transaction gets its own group`() {
        newDoc("a")
        newDoc("b")

        val groups = revisions().map { it["change_group_id"] }
        assertThat(revisions().map { it["author_id"] }).containsOnlyNulls()
        assertThat(groups).doesNotHaveDuplicates().hasSize(2)
    }

    @Test
    fun `three transactions in one change group share its id`() {
        val group = UUID.randomUUID()
        ChangeGroup.run(group) {
            newDoc("one")
            newDoc("two")
            newDoc("three")
        }
        newDoc("outside")

        val groups = revisions().map { it["change_group_id"] }
        assertThat(groups.take(3)).containsOnly(group)
        assertThat(groups.last()).isNotEqualTo(group)
        assertThat(ChangeGroup.current()).isNull()
    }

    @Test
    fun `the time of the revision follows the test clock`() {
        newDoc("early")
        clock.advance(Duration.ofHours(3))
        newDoc("late")

        val times = revisions().map { (it["occurred_at"] as java.sql.Timestamp).toInstant() }
        assertThat(Duration.between(times[0], times[1])).isEqualTo(Duration.ofHours(3))
    }
}

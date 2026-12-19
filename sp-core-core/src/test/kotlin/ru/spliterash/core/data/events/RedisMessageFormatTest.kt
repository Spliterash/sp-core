package ru.spliterash.core.data.events

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import java.io.File
import java.time.Instant
import java.util.UUID

class RedisMessageFormatTest {
    private val mapper = JsonMapper.builder().findAndAddModules().build()

    private val documented: String = File("../docs/data/events.md").readText()
        .substringAfter("```json\n").substringBefore("\n```")

    @Test
    fun `the JSON example of the document is a readable version 1 message`() {
        val message = mapper.readValue(documented, EventMessage::class.java)

        assertThat(message.v).isEqualTo(1)
        assertThat(message.kind).isEqualTo(ChangeKind.UPDATED)
        assertThat(message.topic).isEqualTo("entity.AccountBan")
        assertThat(message.entityType).isEqualTo("AccountBan")
        assertThat(message.version).isEqualTo(4)
        assertThat(message.occurredAt).isEqualTo(Instant.parse("2026-12-19T10:00:00Z"))
        assertThat(message.toNotification().data).isNull()
    }

    @Test
    fun `a message we write has exactly the documented fields`() {
        val notification = ChangeNotification("entity.AccountBan", ChangeKind.UPDATED, "AccountBan", UUID.randomUUID(), 4, Instant.parse("2026-12-19T10:00:00Z"))

        val written = mapper.readTree(mapper.writeValueAsString(EventMessage.of("instance-1", notification)))

        assertThat(written.propertyNames().asSequence().toList()).containsExactlyElementsOf(mapper.readTree(documented).propertyNames().asSequence().toList())
        assertThat(written.get("v").asInt()).isEqualTo(1)
        assertThat(written.get("origin").asString()).isEqualTo("instance-1")
    }
}

package ru.spliterash.core.util

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class PeriodKeyTest {
    private val moscow = ZoneId.of("Europe/Moscow")

    @Test
    fun `the border of the period is the border in the given zone`() {
        val instant = Instant.parse("2026-12-18T21:30:00Z")

        assertThat(PeriodKey.of(instant, PeriodUnit.DAY, moscow)).isEqualTo("2026-12-19")
        assertThat(PeriodKey.of(instant, PeriodUnit.DAY, ZoneOffset.UTC)).isEqualTo("2026-12-18")
        assertThat(PeriodKey.of(instant, PeriodUnit.ISO_WEEK, moscow)).isEqualTo("2026-W51")
        assertThat(PeriodKey.of(instant, PeriodUnit.MONTH, moscow)).isEqualTo("2026-12")
    }

    @Test
    fun `an ISO week at the turn of the year belongs to the year of its Thursday`() {
        assertThat(PeriodKey.of(Instant.parse("2027-01-01T12:00:00Z"), PeriodUnit.ISO_WEEK, ZoneOffset.UTC)).isEqualTo("2026-W53")
        assertThat(PeriodKey.of(Instant.parse("2024-12-30T12:00:00Z"), PeriodUnit.ISO_WEEK, ZoneOffset.UTC)).isEqualTo("2025-W01")
        assertThat(PeriodKey.of(Instant.parse("2026-01-31T23:30:00Z"), PeriodUnit.MONTH, moscow)).isEqualTo("2026-02")
    }
}

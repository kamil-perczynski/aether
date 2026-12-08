package io.aether.controllers

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper
import java.time.OffsetDateTime
import java.time.ZoneOffset

class SdkMetricsPayloadsTest {

    private val jsonMapper = JsonMapper.builder().build()

    @Test
    fun `should read the bucket stop in the formats SDKs send`() {
        // given stops with an offset, a Java zone id and a plain instant
        val stops = listOf("2026-12-08T10:15:00+01:00", "2026-12-08T09:15:00Z[UTC]", "2026-12-08T09:15:00.000Z")

        // when reading reports with them
        val parsed = stops.map { stop ->
            SdkMetricsPayloads.toReport(jsonMapper.readTree("""{"appName":"a","bucket":{"stop":"$stop","toggles":{}}}"""), "development")!!.stop
        }

        // then all are the same instant
        assertThat(parsed.map { it.toInstant() }.distinct()).containsExactly(OffsetDateTime.of(2026, 12, 8, 9, 15, 0, 0, ZoneOffset.UTC).toInstant())
    }

    @Test
    fun `should use now for missing or future stops and ignore negative counts`() {
        // given a report without a stop and one from the future, with a negative count
        val missing = SdkMetricsPayloads.toReport(jsonMapper.readTree("""{"appName":"a","bucket":{"toggles":{"t":{"yes":-3,"no":2}}}}"""), "dev")!!
        val future = SdkMetricsPayloads.toReport(jsonMapper.readTree("""{"appName":"a","bucket":{"stop":"2999-01-01T00:00:00Z"}}"""), "dev")!!

        // then both are stamped now, and the negative count is zero
        val now = OffsetDateTime.now()
        assertThat(missing.stop).isBetween(now.minusMinutes(1), now.plusMinutes(1))
        assertThat(future.stop).isBetween(now.minusMinutes(1), now.plusMinutes(1))
        assertThat(missing.toggles.single().yes).isZero()
        assertThat(missing.toggles.single().no).isEqualTo(2)
    }
}

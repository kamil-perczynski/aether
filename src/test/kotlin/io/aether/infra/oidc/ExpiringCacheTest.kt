package io.aether.infra.oidc

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class ExpiringCacheTest {

    private val clock = MutableClock(Instant.parse("2026-12-08T12:00:00Z"))
    private val cache = ExpiringCache<String, String>(Duration.ofSeconds(15), clock)

    @Test
    fun `should return value within ttl`() {
        // given a cached value
        cache.put("token", "profile")

        // when reading it just before it expires
        clock.advance(Duration.ofSeconds(14))

        // then it is still there
        assertThat(cache.get("token")).isEqualTo("profile")
    }

    @Test
    fun `should forget value once ttl passed`() {
        // given a cached value
        cache.put("token", "profile")

        // when the ttl passes
        clock.advance(Duration.ofSeconds(15))

        // then it is gone
        assertThat(cache.get("token")).isNull()
    }

    @Test
    fun `should restart ttl when value is put again`() {
        // given a value refreshed after ten seconds
        cache.put("token", "old")
        clock.advance(Duration.ofSeconds(10))
        cache.put("token", "new")

        // when the original ttl would have passed
        clock.advance(Duration.ofSeconds(10))

        // then the refreshed value is returned
        assertThat(cache.get("token")).isEqualTo("new")
    }

    @Test
    fun `should return null for unknown key`() {
        assertThat(cache.get("unknown")).isNull()
    }
}

private class MutableClock(private var now: Instant) : Clock() {

    fun advance(duration: Duration) {
        now = now.plus(duration)
    }

    override fun instant(): Instant {
        return now
    }

    override fun getZone(): ZoneId {
        return ZoneOffset.UTC
    }

    override fun withZone(zone: ZoneId): Clock {
        return this
    }
}

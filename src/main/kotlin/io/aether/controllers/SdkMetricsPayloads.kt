package io.aether.controllers

import io.aether.domain.metrics.ClientRegistration
import io.aether.domain.metrics.MetricsReport
import io.aether.domain.metrics.ToggleCounts
import tools.jackson.databind.JsonNode
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeParseException

/** Reads the Unleash SDK register and metrics bodies; returns null when the body isn't one. */
object SdkMetricsPayloads {

    fun toRegistration(body: JsonNode?, environment: String): ClientRegistration? {
        val appName = text(body, "appName") ?: return null
        return ClientRegistration(
            appName = appName,
            instanceId = text(body, "instanceId") ?: "unknown",
            environment = environment,
            sdkVersion = text(body, "sdkVersion"),
            seenAt = OffsetDateTime.now(),
        )
    }

    fun toReport(body: JsonNode?, environment: String): MetricsReport? {
        val appName = text(body, "appName") ?: return null
        val bucket = body?.get("bucket")?.takeIf { it.isObject } ?: return null
        val toggles = bucket.get("toggles")?.takeIf { it.isObject }?.properties().orEmpty().map { (name, counts) ->
            ToggleCounts(
                featureName = name,
                yes = count(counts.get("yes")),
                no = count(counts.get("no")),
                variants = counts.get("variants")?.takeIf { it.isObject }?.properties().orEmpty()
                    .associate { (variant, value) -> variant to count(value) },
            )
        }
        val now = OffsetDateTime.now(ZoneOffset.UTC)
        // A skewed SDK clock must not create buckets in the future
        val stop = text(bucket, "stop")?.let(::parseTimestamp)?.takeIf { it.isBefore(now) } ?: now
        return MetricsReport(
            appName = appName,
            instanceId = text(body, "instanceId") ?: "unknown",
            environment = environment,
            stop = stop,
            toggles = toggles,
        )
    }

    private fun text(node: JsonNode?, field: String): String? {
        val value = node?.get(field) ?: return null
        return if (value.isString) value.asString().takeIf { it.isNotBlank() } else null
    }

    private fun count(node: JsonNode?): Long {
        return if (node != null && node.isNumber) node.asLong().coerceAtLeast(0) else 0
    }

    // SDKs differ: offsets, zone ids (Java's [UTC]) or plain instants
    private fun parseTimestamp(text: String): OffsetDateTime? {
        val parsers = listOf<(String) -> OffsetDateTime>(
            { OffsetDateTime.parse(it) },
            { ZonedDateTime.parse(it).toOffsetDateTime() },
            { Instant.parse(it).atOffset(ZoneOffset.UTC) },
        )
        for (parse in parsers) {
            try {
                return parse(text)
            } catch (_: DateTimeParseException) {
                continue
            }
        }
        return null
    }
}

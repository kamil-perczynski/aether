package io.aether.domain.cache

import com.fasterxml.jackson.annotation.JsonPropertyDescription

data class CacheProps(
    @param:JsonPropertyDescription(
        "How long the toggle snapshot SDKs read from may be reused. Changes made through this instance apply at once; " +
            "the TTL bounds how stale other instances can be."
    )
    val snapshotTtlMs: Long = 10_000,
    @param:JsonPropertyDescription("How long an SDK token lookup is reused. Revoking a token evicts it at once on this instance.")
    val apiTokenTtlMs: Long = 30_000,
    @param:JsonPropertyDescription("Most API token lookups kept, unknown secrets included")
    val apiTokenMaxSize: Long = 10_000,
)

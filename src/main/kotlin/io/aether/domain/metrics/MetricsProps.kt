package io.aether.domain.metrics

import com.fasterxml.jackson.annotation.JsonPropertyDescription

data class MetricsProps(
    @param:JsonPropertyDescription("Days of hourly evaluation counts to keep")
    val retentionDays: Long = 30,
)

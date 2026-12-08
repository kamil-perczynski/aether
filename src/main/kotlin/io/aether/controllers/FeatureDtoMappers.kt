package io.aether.controllers

import io.aether.api.dto.ConstraintDto
import io.aether.api.dto.FeatureDto
import io.aether.api.dto.FeatureEnvironmentDto
import io.aether.api.dto.StrategyDto
import io.aether.api.dto.StrategyWriteDto
import io.aether.api.dto.VariantDto
import io.aether.api.dto.VariantOverrideDto
import io.aether.api.dto.VariantPayloadDto
import io.aether.domain.feature.Constraint
import io.aether.domain.feature.ConstraintOperator
import io.aether.domain.feature.Feature
import io.aether.domain.feature.Strategy
import io.aether.domain.feature.StrategyWrite
import io.aether.domain.feature.Variant
import io.aether.domain.feature.VariantOverride
import io.aether.domain.feature.VariantPayload
import io.aether.domain.feature.VariantWrite
import io.aether.domain.feature.WeightType
import java.time.OffsetDateTime

fun toFeatureDto(feature: Feature, lastEvaluatedAt: OffsetDateTime?): FeatureDto {
    return FeatureDto(
        name = feature.name,
        project = feature.project,
        description = feature.description,
        type = feature.type,
        stale = feature.stale,
        impressionData = feature.impressionData,
        environments = feature.environments.map {
            FeatureEnvironmentDto(
                name = it.environment,
                enabled = it.enabled,
                strategies = it.strategies.map(::toStrategyDto),
                variants = it.variants.map(::toVariantDto),
            )
        },
        createdAt = feature.createdAt,
        lastModifiedAt = feature.lastModifiedAt,
        archivedAt = feature.archivedAt,
        lastEvaluatedAt = lastEvaluatedAt,
    )
}

fun toStrategyDto(strategy: Strategy): StrategyDto {
    return StrategyDto(
        id = strategy.id,
        name = strategy.name,
        title = strategy.title,
        parameters = strategy.parameters,
        constraints = strategy.constraints.map(::toConstraintDto),
        variants = strategy.variants.map(::toVariantDto),
        sortOrder = strategy.sortOrder,
        disabled = strategy.disabled,
    )
}

fun toConstraintDto(constraint: Constraint): ConstraintDto {
    return ConstraintDto(
        contextName = constraint.contextName,
        operator = constraint.operator.name,
        propertyValues = constraint.values,
        value = constraint.value,
        inverted = constraint.inverted,
        caseInsensitive = constraint.caseInsensitive,
    )
}

fun toVariantDto(variant: Variant): VariantDto {
    return VariantDto(
        name = variant.name,
        weight = variant.weight,
        weightType = variant.weightType.value,
        stickiness = variant.stickiness,
        payload = variant.payload?.let { VariantPayloadDto(type = it.type, value = it.value) },
        overrides = variant.overrides.map { VariantOverrideDto(contextName = it.contextName, propertyValues = it.values) },
    )
}

fun toStrategyWrite(dto: StrategyWriteDto): StrategyWrite {
    return StrategyWrite(
        name = dto.name,
        title = dto.title,
        parameters = dto.parameters.orEmpty(),
        constraints = dto.constraints.orEmpty().map(::toConstraint),
        variants = dto.variants.orEmpty().map(::toVariantWrite),
        sortOrder = dto.sortOrder,
        disabled = dto.disabled ?: false,
    )
}

fun toVariantWrite(dto: VariantDto): VariantWrite {
    return VariantWrite(
        name = dto.name,
        weight = dto.weight,
        weightType = WeightType.entries.first { it.value == dto.weightType },
        stickiness = dto.stickiness,
        payload = dto.payload?.let { VariantPayload(type = it.type, value = it.value) },
        overrides = dto.overrides.orEmpty().map { VariantOverride(contextName = it.contextName, values = it.propertyValues) },
    )
}

fun toConstraint(dto: ConstraintDto): Constraint {
    return Constraint(
        contextName = dto.contextName,
        operator = ConstraintOperator.valueOf(dto.operator),
        values = dto.propertyValues.orEmpty(),
        value = dto.value,
        inverted = dto.inverted ?: false,
        caseInsensitive = dto.caseInsensitive ?: false,
    )
}

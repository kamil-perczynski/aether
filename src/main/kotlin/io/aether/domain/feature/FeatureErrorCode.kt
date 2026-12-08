package io.aether.domain.feature

import io.github.ktor_batterypack.core.exception.ErrorCode

enum class FeatureErrorCode(override val message: String) : ErrorCode {
    FEATURE_EXISTS("A feature toggle with this name already exists"),
    STRATEGY_INVALID("Invalid strategy: %s"),
    VARIANTS_INVALID("Invalid variants: %s");

    override val code: String
        get() = name
}

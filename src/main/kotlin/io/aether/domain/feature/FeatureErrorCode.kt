package io.aether.domain.feature

import io.github.ktor_batterypack.core.exception.ErrorCode

enum class FeatureErrorCode(override val message: String) : ErrorCode {
    FEATURE_EXISTS("A feature toggle with this name already exists; it may be archived"),
    STRATEGY_INVALID("Invalid strategy: %s"),
    VARIANTS_INVALID("Invalid variants: %s"),
    IMPORT_INVALID("The import can't be applied: %s");

    override val code: String
        get() = name
}

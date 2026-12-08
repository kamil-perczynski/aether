package io.aether.domain.environment

import io.github.ktor_batterypack.core.exception.ErrorCode

enum class EnvironmentErrorCode(override val message: String) : ErrorCode {
    ENVIRONMENT_EXISTS("An environment with this name already exists"),
    ENVIRONMENT_HAS_TOKENS("The environment still has API tokens; revoke them first");

    override val code: String
        get() = name
}

package io.aether.domain

import io.aether.domain.feature.FeatureCreate
import io.aether.domain.token.ApiTokenCreate
import io.aether.domain.token.ApiTokenType
import java.util.UUID

fun uniqueName(prefix: String): String {
    return "$prefix-${UUID.randomUUID().toString().take(8)}"
}

fun featureCreate(
    name: String = uniqueName("feature"),
    type: String? = null,
    description: String? = null,
): FeatureCreate {
    return FeatureCreate(name = name, description = description, type = type)
}

fun apiTokenCreate(type: ApiTokenType, environment: String): ApiTokenCreate {
    return ApiTokenCreate(name = uniqueName("token"), type = type, environment = environment)
}

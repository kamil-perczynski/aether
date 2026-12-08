package io.aether.domain.environment

data class Environment(
    val name: String,
    val type: String,
    val sortOrder: Int,
)

data class EnvironmentCreate(
    val name: String,
    val type: String,
    val sortOrder: Int?,
)

data class EnvironmentUpdate(
    val type: String,
    val sortOrder: Int,
)

package io.aether.controllers

import io.aether.api.dto.DevTokenRequestDto
import io.aether.api.dto.TaskCreateDto
import io.github.ktor_batterypack.annotation.JsonValidator
import io.github.ktor_batterypack.validation.ValidationParamType
import io.github.ktor_batterypack.validation.ValidationResult
import tools.jackson.databind.JsonNode

@JsonValidator
interface ApiValidator {

    companion object : ApiValidator by ApiValidatorImpl()

    @ValidationParamType(TaskCreateDto::class)
    fun validateTaskCreate(json: JsonNode): ValidationResult<JsonNode>

    @ValidationParamType(DevTokenRequestDto::class)
    fun validateDevTokenRequest(json: JsonNode): ValidationResult<JsonNode>
}

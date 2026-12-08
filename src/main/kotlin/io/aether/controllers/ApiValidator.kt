package io.aether.controllers

import io.aether.api.dto.ApiTokenCreateDto
import io.aether.api.dto.EnvironmentCreateDto
import io.aether.api.dto.EnvironmentUpdateDto
import io.aether.api.dto.FeatureCreateDto
import io.aether.api.dto.ExportRequestDto
import io.aether.api.dto.FeatureUpdateDto
import io.aether.api.dto.ImportRequestDto
import io.aether.api.dto.PermissionsRequestDto
import io.aether.api.dto.PlaygroundRequestDto
import io.aether.api.dto.StrategyWriteDto
import io.aether.api.dto.VariantsWriteDto
import io.github.ktor_batterypack.annotation.JsonValidator
import io.github.ktor_batterypack.validation.ValidationParamType
import io.github.ktor_batterypack.validation.ValidationResult
import tools.jackson.databind.JsonNode

@JsonValidator
interface ApiValidator {

    companion object : ApiValidator by ApiValidatorImpl()

    @ValidationParamType(FeatureCreateDto::class)
    fun validateFeatureCreate(json: JsonNode): ValidationResult<JsonNode>

    @ValidationParamType(FeatureUpdateDto::class)
    fun validateFeatureUpdate(json: JsonNode): ValidationResult<JsonNode>

    @ValidationParamType(ExportRequestDto::class)
    fun validateExportRequest(json: JsonNode): ValidationResult<JsonNode>

    @ValidationParamType(ImportRequestDto::class)
    fun validateImportRequest(json: JsonNode): ValidationResult<JsonNode>

    @ValidationParamType(PermissionsRequestDto::class)
    fun validatePermissionsRequest(json: JsonNode): ValidationResult<JsonNode>

    @ValidationParamType(ApiTokenCreateDto::class)
    fun validateApiTokenCreate(json: JsonNode): ValidationResult<JsonNode>

    @ValidationParamType(EnvironmentCreateDto::class)
    fun validateEnvironmentCreate(json: JsonNode): ValidationResult<JsonNode>

    @ValidationParamType(EnvironmentUpdateDto::class)
    fun validateEnvironmentUpdate(json: JsonNode): ValidationResult<JsonNode>

    @ValidationParamType(StrategyWriteDto::class)
    fun validateStrategyWrite(json: JsonNode): ValidationResult<JsonNode>

    @ValidationParamType(VariantsWriteDto::class)
    fun validateVariantsWrite(json: JsonNode): ValidationResult<JsonNode>

    @ValidationParamType(PlaygroundRequestDto::class)
    fun validatePlaygroundRequest(json: JsonNode): ValidationResult<JsonNode>
}

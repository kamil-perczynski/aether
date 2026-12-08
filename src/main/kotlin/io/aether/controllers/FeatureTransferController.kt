package io.aether.controllers

import io.aether.api.dto.ExportRequestDto
import io.aether.api.dto.ImportIssueDto
import io.aether.api.dto.ImportRequestDto
import io.aether.api.dto.ImportValidationDto
import io.aether.domain.feature.Constraint
import io.aether.domain.feature.Feature
import io.aether.domain.feature.FeatureService
import io.aether.domain.feature.Strategy
import io.aether.domain.feature.StrategyWrite
import io.aether.domain.feature.Variant
import io.aether.domain.transfer.FeatureImport
import io.aether.domain.transfer.FeatureTransferService
import io.aether.domain.transfer.ImportIssue
import io.aether.domain.transfer.ImportReport
import io.aether.domain.transfer.ImportedFeature
import io.aether.domain.transfer.ImportedStrategy
import io.aether.infra.oidc.OidcAuthScheme
import io.github.ktor_batterypack.authz.PermissionChecker
import io.github.ktor_batterypack.core.ktor.JsonBinder
import io.github.ktor_batterypack.core.ktor.KtorController
import io.ktor.http.ContentDisposition
import io.ktor.http.HttpHeaders
import io.ktor.server.auth.authenticateWith
import io.ktor.server.auth.principal
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Routing
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.utils.io.ExperimentalKtorApi
import org.koin.core.annotation.Singleton
import java.time.Instant

@Singleton
class FeatureTransferController(
    private val transferService: FeatureTransferService,
    private val jsonBinder: JsonBinder,
    private val authScheme: OidcAuthScheme,
    private val permissionChecker: PermissionChecker,
    private val featureAccess: FeatureAccess,
    private val actors: ActorResolver,
) : KtorController {

    @OptIn(ExperimentalKtorApi::class)
    override fun register(routing: Routing) {
        routing.authenticateWith(authScheme.jwt) {
            route("/api/admin/features-batch") {
                post("/export") {
                    permissionChecker.checkPermission(call.principal, FEATURE_EXPORT)
                    val request = jsonBinder.bindBody<ExportRequestDto>(call, ApiValidator::validateExportRequest)
                    val features = transferService.export(request.environment, request.features.orEmpty())
                    if (request.downloadFile == true) {
                        // Unleash names its export files the same way
                        val filename = Instant.now().toString().replace(":", "_") + "-export.json"
                        call.response.header(
                            HttpHeaders.ContentDisposition,
                            ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, filename).toString(),
                        )
                    }
                    call.respond(toUnleashExport(features, request.environment))
                }

                post("/validate") {
                    val request = jsonBinder.bindBody<ImportRequestDto>(call, ApiValidator::validateImportRequest)
                    featureAccess.checkImportIn(call.principal, request.environment)
                    call.respond(toValidationDto(transferService.validate(toFeatureImport(request))))
                }

                post("/import") {
                    val request = jsonBinder.bindBody<ImportRequestDto>(call, ApiValidator::validateImportRequest)
                    featureAccess.checkImportIn(call.principal, request.environment)
                    val report = transferService.import(toFeatureImport(request), actors.resolve(call, call.principal))
                    call.respond(toValidationDto(report))
                }
            }
        }
    }
}

// Built field by field to match Unleash's export exactly, e.g. no "value" key on list constraints
private fun toUnleashExport(features: List<Feature>, environment: String): Map<String, Any?> {
    val states = features.map { it to it.stateIn(environment) }
    val contextNames = states
        .flatMap { (_, state) -> state.strategies.flatMap { strategy -> strategy.constraints.map { it.contextName } } }
        .distinct()
    return linkedMapOf(
        "features" to features.map {
            linkedMapOf(
                "name" to it.name,
                "type" to it.type,
                "description" to it.description,
                "project" to it.project,
                "stale" to it.stale,
                "impressionData" to it.impressionData,
                "archived" to false,
            )
        },
        "featureStrategies" to states.flatMap { (feature, state) ->
            state.strategies.sortedBy { it.sortOrder }.map { toExportStrategy(feature.name, it) }
        },
        "featureEnvironments" to states.map { (feature, state) ->
            linkedMapOf(
                "enabled" to state.enabled,
                "featureName" to feature.name,
                "environment" to environment,
                "variants" to state.variants.map { toExportVariant(it, withOverrides = true) },
                "name" to feature.name,
            )
        },
        // Unleash creates context fields used by constraints when they are missing on import
        "contextFields" to contextNames.mapIndexed { index, name ->
            linkedMapOf("name" to name, "description" to "", "stickiness" to false, "sortOrder" to index, "legalValues" to emptyList<Any>())
        },
        "featureTags" to emptyList<Any>(),
        "segments" to emptyList<Any>(),
        "tagTypes" to emptyList<Any>(),
        "dependencies" to emptyList<Any>(),
        "links" to emptyList<Any>(),
    )
}

private fun toExportStrategy(featureName: String, strategy: Strategy): Map<String, Any?> {
    return linkedMapOf(
        "name" to strategy.name,
        "id" to strategy.id.toString(),
        "featureName" to featureName,
        "title" to strategy.title,
        "parameters" to strategy.parameters,
        "constraints" to strategy.constraints.map(::toExportConstraint),
        "variants" to strategy.variants.map { toExportVariant(it, withOverrides = false) },
        "disabled" to strategy.disabled,
        "segments" to emptyList<Any>(),
    )
}

private fun toExportConstraint(constraint: Constraint): Map<String, Any?> {
    val result = linkedMapOf<String, Any?>(
        "contextName" to constraint.contextName,
        "operator" to constraint.operator.name,
        "values" to constraint.values,
        "inverted" to constraint.inverted,
        "caseInsensitive" to constraint.caseInsensitive,
    )
    if (constraint.value != null) {
        result["value"] = constraint.value
    }
    return result
}

private fun toExportVariant(variant: Variant, withOverrides: Boolean): Map<String, Any?> {
    val result = linkedMapOf<String, Any?>(
        "name" to variant.name,
        "weight" to variant.weight,
        "weightType" to variant.weightType.value,
        "stickiness" to variant.stickiness,
    )
    if (variant.payload != null) {
        result["payload"] = linkedMapOf("type" to variant.payload.type, "value" to variant.payload.value)
    }
    if (withOverrides) {
        result["overrides"] = variant.overrides.map { linkedMapOf("contextName" to it.contextName, "values" to it.values) }
    }
    return result
}

// An export comes from one environment and may be imported into another, so its state applies whatever its name
private fun toFeatureImport(request: ImportRequestDto): FeatureImport {
    val data = request.data
    val names = data.features.map { it.name }.toSet()
    val strategies = data.featureStrategies.orEmpty().groupBy { it.featureName }
    val states = data.featureEnvironments.orEmpty().groupBy { it.featureName }
    return FeatureImport(
        environment = request.environment,
        features = data.features.map { feature ->
            val featureStates = states[feature.name].orEmpty()
            val state = featureStates.firstOrNull { it.environment == request.environment } ?: featureStates.firstOrNull()
            ImportedFeature(
                name = feature.name,
                type = feature.type ?: FeatureService.DEFAULT_TYPE,
                description = feature.description,
                stale = feature.stale ?: false,
                impressionData = feature.impressionData ?: false,
                archived = feature.archived ?: false,
                enabled = state?.enabled,
                strategies = strategies[feature.name].orEmpty()
                    .sortedBy { it.sortOrder ?: Int.MAX_VALUE }
                    .map {
                        ImportedStrategy(
                            strategy = StrategyWrite(
                                name = it.name,
                                title = it.title,
                                parameters = it.parameters.orEmpty(),
                                constraints = it.constraints.orEmpty().map(::toConstraint),
                                variants = it.variants.orEmpty().map(::toVariantWrite),
                                sortOrder = null,
                                disabled = it.disabled ?: false,
                            ),
                            usesSegments = it.segments.orEmpty().isNotEmpty(),
                        )
                    },
                variants = state?.variants.orEmpty().map(::toVariantWrite),
            )
        },
        skipped = mapOf(
            "tags" to data.featureTags.orEmpty().size,
            "tag types" to data.tagTypes.orEmpty().size,
            "context fields" to data.contextFields.orEmpty().size,
            "segments" to data.segments.orEmpty().size,
            "dependencies" to data.dependencies.orEmpty().size,
            "links" to data.links.orEmpty().size,
        ),
        orphans = (strategies.keys + states.keys).filter { it !in names }.distinct(),
    )
}

private fun toValidationDto(report: ImportReport): ImportValidationDto {
    return ImportValidationDto(
        errors = report.errors.map(::toIssueDto),
        warnings = report.warnings.map(::toIssueDto),
        permissions = emptyList(),
        created = report.created,
        updated = report.updated,
        turnedOn = report.turnedOn,
        turnedOff = report.turnedOff,
    )
}

private fun toIssueDto(issue: ImportIssue): ImportIssueDto {
    return ImportIssueDto(message = issue.message, affectedItems = issue.affectedItems)
}

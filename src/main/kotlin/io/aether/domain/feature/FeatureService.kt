package io.aether.domain.feature

import io.aether.domain.Transactions
import io.aether.domain.environment.EnvironmentRepo
import io.aether.domain.evaluation.EvaluationContext
import io.aether.domain.evaluation.FeatureEvaluator
import io.github.ktor_batterypack.core.exception.ErrorCodeException
import io.github.ktor_batterypack.core.exception.ResourceMissingException
import org.koin.core.annotation.Singleton
import org.slf4j.LoggerFactory
import java.time.OffsetDateTime
import java.util.UUID

private val log = LoggerFactory.getLogger(FeatureService::class.java)

@Singleton
class FeatureService(
    private val featureRepo: FeatureRepo,
    private val environmentRepo: EnvironmentRepo,
    private val featureEvaluator: FeatureEvaluator,
    private val transactions: Transactions,
) {

    suspend fun findAll(): List<Feature> {
        log.debug("Finding all features")
        return transactions.inTransaction {
            featureRepo.findAll()
        }
    }

    suspend fun find(name: String): Feature {
        log.debug("Finding feature {}", name)
        return transactions.inTransaction {
            featureRepo.find(name)
        }
    }

    suspend fun create(command: FeatureCreate): Feature {
        log.info("Creating feature {} of type {}", command.name, command.type ?: DEFAULT_TYPE)
        return transactions.inTransaction {
            if (featureRepo.tryFind(command.name) != null) {
                throw ErrorCodeException(FeatureErrorCode.FEATURE_EXISTS)
            }
            val now = OffsetDateTime.now()
            val feature = Feature(
                name = command.name,
                project = DEFAULT_PROJECT,
                description = command.description?.takeIf { it.isNotBlank() },
                type = command.type ?: DEFAULT_TYPE,
                stale = false,
                impressionData = false,
                environments = environmentRepo.findAll().map {
                    FeatureEnvironment(it.name, enabled = false, strategies = emptyList(), variants = emptyList())
                },
                createdAt = now,
                lastModifiedAt = now,
            )
            featureRepo.create(feature)
        }
    }

    suspend fun delete(name: String) {
        log.info("Deleting feature {}", name)
        transactions.inTransaction {
            featureRepo.delete(featureRepo.find(name))
        }
    }

    suspend fun setEnabled(name: String, environment: String, enabled: Boolean): Feature {
        log.info("Turning feature {} {} in {}", name, if (enabled) "on" else "off", environment)
        return transactions.inTransaction {
            val feature = featureRepo.find(name)
            val state = feature.stateIn(environmentRepo.find(environment).name)
            if (state.enabled == enabled) {
                feature
            } else {
                featureRepo.update(feature.withState(state.copy(enabled = enabled), OffsetDateTime.now()))
            }
        }
    }

    suspend fun addStrategy(name: String, environment: String, command: StrategyWrite): Feature {
        log.info("Adding {} strategy to feature {} in {}", command.name, name, environment)
        return transactions.inTransaction {
            val feature = featureRepo.find(name)
            val state = feature.stateIn(environmentRepo.find(environment).name)
            val nextSortOrder = (state.strategies.maxOfOrNull { it.sortOrder } ?: -1) + 1
            val strategy = StrategyRules.build(UUID.randomUUID(), command, feature.name, nextSortOrder)
            val strategies = (state.strategies + strategy).sortedBy { it.sortOrder }
            featureRepo.update(feature.withState(state.copy(strategies = strategies), OffsetDateTime.now()))
        }
    }

    suspend fun updateStrategy(name: String, environment: String, strategyId: UUID, command: StrategyWrite): Feature {
        log.info("Updating strategy {} of feature {} in {}", strategyId, name, environment)
        return transactions.inTransaction {
            val feature = featureRepo.find(name)
            val state = feature.stateIn(environmentRepo.find(environment).name)
            val existing = findStrategy(state, strategyId)
            val strategy = StrategyRules.build(existing.id, command, feature.name, existing.sortOrder)
            val strategies = state.strategies.map { if (it.id == strategyId) strategy else it }.sortedBy { it.sortOrder }
            featureRepo.update(feature.withState(state.copy(strategies = strategies), OffsetDateTime.now()))
        }
    }

    suspend fun deleteStrategy(name: String, environment: String, strategyId: UUID): Feature {
        log.info("Deleting strategy {} of feature {} in {}", strategyId, name, environment)
        return transactions.inTransaction {
            val feature = featureRepo.find(name)
            val state = feature.stateIn(environmentRepo.find(environment).name)
            findStrategy(state, strategyId)
            val strategies = state.strategies.filter { it.id != strategyId }
            featureRepo.update(feature.withState(state.copy(strategies = strategies), OffsetDateTime.now()))
        }
    }

    suspend fun setVariants(name: String, environment: String, commands: List<VariantWrite>): Feature {
        log.info("Setting {} variants of feature {} in {}", commands.size, name, environment)
        return transactions.inTransaction {
            val feature = featureRepo.find(name)
            val state = feature.stateIn(environmentRepo.find(environment).name)
            val variants = VariantRules.build(commands, allowOverrides = true)
            featureRepo.update(feature.withState(state.copy(variants = variants), OffsetDateTime.now()))
        }
    }

    suspend fun clientFeatures(environment: String): List<ClientFeature> {
        log.debug("Listing client features in {}", environment)
        return transactions.inTransaction {
            featureRepo.findAll().map { toClientFeature(it, environment) }
        }
    }

    suspend fun clientFeature(name: String, environment: String): ClientFeature {
        log.debug("Finding client feature {} in {}", name, environment)
        return transactions.inTransaction {
            toClientFeature(featureRepo.find(name), environment)
        }
    }

    suspend fun evaluateEnabled(environment: String, context: EvaluationContext): List<EvaluatedFeature> {
        log.debug("Evaluating enabled features in {}", environment)
        return transactions.inTransaction {
            featureRepo.findAll()
                .map { evaluate(it, environment, context) }
                .filter { it.enabled }
        }
    }

    suspend fun playground(query: PlaygroundQuery): List<PlaygroundResult> {
        log.debug("Evaluating playground for environments {} and features {}", query.environments, query.features)
        return transactions.inTransaction {
            val environments = if (query.environments.isEmpty()) {
                environmentRepo.findAll().map { it.name }
            } else {
                query.environments.distinct().map { environmentRepo.find(it).name }
            }
            val features = if (query.features.isEmpty()) {
                featureRepo.findAll()
            } else {
                query.features.distinct().map { featureRepo.find(it) }
            }
            features.map { feature ->
                PlaygroundResult(
                    feature = feature,
                    environments = environments.map { environment ->
                        val context = query.context.copy(environment = environment)
                        EnvironmentEvaluation(environment, featureEvaluator.evaluate(feature.name, feature.stateIn(environment), context))
                    },
                )
            }
        }
    }

    private fun evaluate(feature: Feature, environment: String, context: EvaluationContext): EvaluatedFeature {
        val evaluation = featureEvaluator.evaluate(feature.name, feature.stateIn(environment), context)
        return EvaluatedFeature(
            name = feature.name,
            impressionData = feature.impressionData,
            enabled = evaluation.enabled,
            variant = evaluation.variant,
        )
    }

    private fun toClientFeature(feature: Feature, environment: String): ClientFeature {
        val state = feature.stateIn(environment)
        val active = state.strategies.filter { !it.disabled }
        return ClientFeature(
            name = feature.name,
            description = feature.description,
            type = feature.type,
            project = feature.project,
            stale = feature.stale,
            impressionData = feature.impressionData,
            // Only disabled strategies left means nobody matches; SDKs would read an empty list as everyone
            enabled = state.enabled && (state.strategies.isEmpty() || active.isNotEmpty()),
            strategies = if (state.strategies.isEmpty()) listOf(DEFAULT_STRATEGY) else active,
            variants = state.variants,
        )
    }

    private fun findStrategy(state: FeatureEnvironment, strategyId: UUID): Strategy {
        return state.strategies.firstOrNull { it.id == strategyId }
            ?: throw ResourceMissingException(Strategy::class.java, strategyId.toString())
    }

    companion object {
        const val DEFAULT_PROJECT = "default"
        const val DEFAULT_TYPE = "release"

        // Toggles without strategies are on for everyone, which SDKs know as the default strategy
        val DEFAULT_STRATEGY = Strategy(
            id = UUID(0, 0),
            name = StrategyNames.DEFAULT,
            title = null,
            parameters = emptyMap(),
            constraints = emptyList(),
            variants = emptyList(),
            sortOrder = 0,
            disabled = false,
        )
    }
}

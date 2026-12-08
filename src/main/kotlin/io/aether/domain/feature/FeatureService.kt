package io.aether.domain.feature

import io.aether.domain.Transactions
import io.aether.domain.environment.EnvironmentRepo
import io.github.ktor_batterypack.core.exception.ErrorCodeException
import org.koin.core.annotation.Singleton
import org.slf4j.LoggerFactory
import java.time.OffsetDateTime

private val log = LoggerFactory.getLogger(FeatureService::class.java)

@Singleton
class FeatureService(
    private val featureRepo: FeatureRepo,
    private val environmentRepo: EnvironmentRepo,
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
                environments = environmentRepo.findAll().map { FeatureEnvironment(it.name, enabled = false) },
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
            val target = environmentRepo.find(environment)
            if (feature.isEnabledIn(target.name) == enabled) {
                feature
            } else {
                featureRepo.update(feature.withEnabled(target, enabled, OffsetDateTime.now()))
            }
        }
    }

    suspend fun evaluateAll(environment: String): List<EvaluatedFeature> {
        log.debug("Evaluating all features in {}", environment)
        return transactions.inTransaction {
            featureRepo.findAll().map { evaluate(it, environment) }
        }
    }

    suspend fun evaluateEnabled(environment: String): List<EvaluatedFeature> {
        log.debug("Evaluating enabled features in {}", environment)
        return transactions.inTransaction {
            featureRepo.findAll()
                .filter { it.isEnabledIn(environment) }
                .map { evaluate(it, environment) }
        }
    }

    suspend fun evaluate(name: String, environment: String): EvaluatedFeature {
        log.debug("Evaluating feature {} in {}", name, environment)
        return transactions.inTransaction {
            evaluate(featureRepo.find(name), environment)
        }
    }

    private fun evaluate(feature: Feature, environment: String): EvaluatedFeature {
        return EvaluatedFeature(
            name = feature.name,
            description = feature.description,
            type = feature.type,
            project = feature.project,
            stale = feature.stale,
            impressionData = feature.impressionData,
            enabled = feature.isEnabledIn(environment),
            strategies = listOf(DEFAULT_STRATEGY),
            variants = emptyList(),
            variant = DISABLED_VARIANT,
        )
    }

    companion object {
        const val DEFAULT_PROJECT = "default"
        const val DEFAULT_TYPE = "release"

        // Simple on/off toggles map to Unleash's built-in strategy that is on for everyone
        val DEFAULT_STRATEGY = Strategy(name = "default", parameters = emptyMap())

        // What Unleash reports for a toggle without variants; SDKs expect it rather than null
        val DISABLED_VARIANT = Variant(name = "disabled", enabled = false)
    }
}

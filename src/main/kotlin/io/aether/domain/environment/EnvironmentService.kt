package io.aether.domain.environment

import io.aether.domain.Transactions
import io.aether.domain.audit.Actor
import io.aether.domain.audit.AuditAction
import io.aether.domain.audit.AuditLog
import io.aether.domain.audit.AuditTargetType
import io.aether.domain.feature.FeatureSnapshots
import io.aether.domain.token.ApiTokenRepo
import io.github.ktor_batterypack.core.exception.ErrorCodeException
import org.koin.core.annotation.Singleton
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger(EnvironmentService::class.java)

@Singleton
class EnvironmentService(
    private val environmentRepo: EnvironmentRepo,
    private val apiTokenRepo: ApiTokenRepo,
    private val auditLog: AuditLog,
    private val snapshots: FeatureSnapshots,
    private val transactions: Transactions,
) {

    suspend fun findAll(): List<Environment> {
        log.debug("Finding all environments")
        return transactions.inTransaction {
            environmentRepo.findAll()
        }
    }

    suspend fun find(name: String): Environment {
        log.debug("Finding environment {}", name)
        return transactions.inTransaction {
            environmentRepo.find(name)
        }
    }

    // Existing toggles need no rows for the new environment: missing state counts as off
    suspend fun create(command: EnvironmentCreate, actor: Actor): Environment {
        log.info("Creating environment {} of type {}", command.name, command.type)
        return change {
            if (environmentRepo.tryFind(command.name) != null) {
                throw ErrorCodeException(EnvironmentErrorCode.ENVIRONMENT_EXISTS)
            }
            val sortOrder = command.sortOrder
                ?: ((environmentRepo.findAll().maxOfOrNull { it.sortOrder } ?: 0) + 1)
            val environment = environmentRepo.create(Environment(name = command.name, type = command.type, sortOrder = sortOrder))
            auditLog.record(actor, AuditAction.ENVIRONMENT_CREATED, AuditTargetType.ENVIRONMENT, environment.name, after = environment)
            environment
        }
    }

    // No renames: API token secrets embed the environment name
    suspend fun update(name: String, command: EnvironmentUpdate, actor: Actor): Environment {
        log.info("Updating environment {} to type {} and sort order {}", name, command.type, command.sortOrder)
        return change {
            val environment = environmentRepo.find(name)
            val updated = environmentRepo.update(environment.copy(type = command.type, sortOrder = command.sortOrder))
            auditLog.record(actor, AuditAction.ENVIRONMENT_UPDATED, AuditTargetType.ENVIRONMENT, name, before = environment, after = updated)
            updated
        }
    }

    // The database would cascade to tokens; refuse instead so SDKs don't silently lose access
    suspend fun delete(name: String, actor: Actor) {
        log.info("Deleting environment {}", name)
        change {
            val environment = environmentRepo.find(name)
            if (apiTokenRepo.existsForEnvironment(environment.name)) {
                throw ErrorCodeException(EnvironmentErrorCode.ENVIRONMENT_HAS_TOKENS)
            }
            environmentRepo.delete(environment)
            auditLog.record(actor, AuditAction.ENVIRONMENT_DELETED, AuditTargetType.ENVIRONMENT, name, before = environment)
        }
    }

    // Environments decide which states SDKs see, so changes invalidate the snapshot once committed
    private suspend fun <T> change(block: suspend () -> T): T {
        val result = transactions.inTransaction(block)
        snapshots.invalidate()
        return result
    }
}

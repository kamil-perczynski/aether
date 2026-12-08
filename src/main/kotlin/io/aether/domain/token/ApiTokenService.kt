package io.aether.domain.token

import io.aether.domain.Transactions
import io.aether.domain.environment.EnvironmentRepo
import org.koin.core.annotation.Singleton
import org.slf4j.LoggerFactory
import java.time.OffsetDateTime

private val log = LoggerFactory.getLogger(ApiTokenService::class.java)

@Singleton
class ApiTokenService(
    private val apiTokenRepo: ApiTokenRepo,
    private val environmentRepo: EnvironmentRepo,
    private val transactions: Transactions,
) {

    suspend fun findAll(): List<ApiToken> {
        log.debug("Finding all API tokens")
        return transactions.inTransaction {
            apiTokenRepo.findAll()
        }
    }

    suspend fun create(command: ApiTokenCreate): ApiToken {
        log.info("Creating {} API token {} for {}", command.type, command.name, command.environment)
        return transactions.inTransaction {
            environmentRepo.find(command.environment)
            val token = ApiToken(
                id = 0,
                name = command.name,
                type = command.type,
                environment = command.environment,
                secret = ApiToken.generateSecret(command.environment),
                createdAt = OffsetDateTime.now(),
            )
            apiTokenRepo.create(token)
        }
    }

    suspend fun delete(id: Long) {
        log.info("Deleting API token {}", id)
        transactions.inTransaction {
            apiTokenRepo.delete(apiTokenRepo.find(id))
        }
    }

    suspend fun authenticate(secret: String, type: ApiTokenType): ApiToken? {
        log.debug("Authenticating {} API token", type)
        return transactions.inTransaction {
            apiTokenRepo.tryFindBySecret(secret)?.takeIf { it.type == type }
        }
    }
}

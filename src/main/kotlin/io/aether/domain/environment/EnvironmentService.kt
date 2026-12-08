package io.aether.domain.environment

import io.aether.domain.Transactions
import org.koin.core.annotation.Singleton
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger(EnvironmentService::class.java)

@Singleton
class EnvironmentService(
    private val environmentRepo: EnvironmentRepo,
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
}

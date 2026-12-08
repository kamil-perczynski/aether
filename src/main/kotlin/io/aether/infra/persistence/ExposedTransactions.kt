package io.aether.infra.persistence

import io.aether.domain.Transactions
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.koin.core.annotation.Singleton

@Singleton
class ExposedTransactions(private val database: Database) : Transactions {

    override suspend fun <T> inTransaction(block: suspend () -> T): T {
        return suspendTransaction(database) {
            block()
        }
    }
}

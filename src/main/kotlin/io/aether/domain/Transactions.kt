package io.aether.domain

/**
 * Repositories never open transactions themselves: each service method wraps its whole use case in one, so the
 * permission checks and audit records added there commit or roll back together with the change.
 */
interface Transactions {
    suspend fun <T> inTransaction(block: suspend () -> T): T
}

package io.aether.infra.persistence

import io.aether.domain.token.ApiToken
import io.aether.domain.token.ApiTokenCreate
import io.aether.domain.token.ApiTokenRepo
import io.aether.domain.token.ApiTokenType
import io.micrometer.core.annotation.Timed
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.koin.core.annotation.Singleton

@Singleton
@Timed
class ExposedApiTokenRepo(private val database: Database) : ApiTokenRepo {

    override suspend fun findAll(): List<ApiToken> = suspendTransaction(database) {
        ApiTokensTable.selectAll()
            .orderBy(ApiTokensTable.id, SortOrder.DESC)
            .map(::toApiToken)
    }

    override suspend fun findBySecret(secret: String): ApiToken? = suspendTransaction(database) {
        ApiTokensTable.selectAll()
            .where { ApiTokensTable.secret eq secret }
            .singleOrNull()
            ?.let(::toApiToken)
    }

    override suspend fun create(token: ApiTokenCreate): ApiToken = suspendTransaction(database) {
        val id = ApiTokensTable.insert {
            it[name] = token.name
            it[type] = token.type.name.lowercase()
            it[environment] = token.environment
            it[secret] = ApiToken.generateSecret(token.environment)
        }[ApiTokensTable.id]
        ApiTokensTable.selectAll()
            .where { ApiTokensTable.id eq id }
            .single()
            .let(::toApiToken)
    }

    override suspend fun delete(id: Long): Boolean = suspendTransaction(database) {
        ApiTokensTable.deleteWhere { ApiTokensTable.id eq id } > 0
    }

    private fun toApiToken(row: ResultRow) = ApiToken(
        id = row[ApiTokensTable.id],
        name = row[ApiTokensTable.name],
        type = ApiTokenType.valueOf(row[ApiTokensTable.type].uppercase()),
        environment = row[ApiTokensTable.environment],
        secret = row[ApiTokensTable.secret],
        createdAt = row[ApiTokensTable.createdAt],
    )
}

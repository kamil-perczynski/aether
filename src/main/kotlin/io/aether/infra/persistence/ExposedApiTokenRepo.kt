package io.aether.infra.persistence

import io.aether.domain.token.ApiToken
import io.aether.domain.token.ApiTokenRepo
import io.aether.domain.token.ApiTokenType
import io.github.ktor_batterypack.core.exception.ResourceMissingException
import io.micrometer.core.annotation.Timed
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.koin.core.annotation.Singleton

@Singleton
@Timed
class ExposedApiTokenRepo : ApiTokenRepo {

    override fun findAll(): List<ApiToken> {
        return ApiTokensTable.selectAll()
            .orderBy(ApiTokensTable.id, SortOrder.DESC)
            .map(::toApiToken)
    }

    override fun find(id: Long): ApiToken {
        return tryFind(id) ?: throw ResourceMissingException(ApiToken::class.java, id)
    }

    override fun tryFind(id: Long): ApiToken? {
        return ApiTokensTable.selectAll()
            .where { ApiTokensTable.id eq id }
            .singleOrNull()
            ?.let(::toApiToken)
    }

    override fun tryFindBySecret(secret: String): ApiToken? {
        return ApiTokensTable.selectAll()
            .where { ApiTokensTable.secret eq secret }
            .singleOrNull()
            ?.let(::toApiToken)
    }

    override fun existsForEnvironment(environment: String): Boolean {
        return !ApiTokensTable.selectAll()
            .where { ApiTokensTable.environment eq environment }
            .limit(1)
            .empty()
    }

    override fun create(token: ApiToken): ApiToken {
        val id = ApiTokensTable.insert {
            it[name] = token.name
            it[type] = token.type.name.lowercase()
            it[environment] = token.environment
            it[secret] = token.secret
            it[createdAt] = token.createdAt
        }[ApiTokensTable.id]
        // Read back so timestamps carry the database's precision
        return find(id)
    }

    override fun delete(token: ApiToken) {
        ApiTokensTable.deleteWhere { ApiTokensTable.id eq token.id }
    }

    private fun toApiToken(row: ResultRow): ApiToken {
        return ApiToken(
            id = row[ApiTokensTable.id],
            name = row[ApiTokensTable.name],
            type = ApiTokenType.valueOf(row[ApiTokensTable.type].uppercase()),
            environment = row[ApiTokensTable.environment],
            secret = row[ApiTokensTable.secret],
            createdAt = row[ApiTokensTable.createdAt],
        )
    }
}

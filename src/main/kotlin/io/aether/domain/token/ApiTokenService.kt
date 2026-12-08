package io.aether.domain.token

import com.github.benmanes.caffeine.cache.Cache
import com.github.benmanes.caffeine.cache.Caffeine
import io.aether.domain.Transactions
import io.aether.domain.audit.Actor
import io.aether.domain.audit.AuditAction
import io.aether.domain.audit.AuditLog
import io.aether.domain.audit.AuditTargetType
import io.aether.domain.cache.CacheProps
import io.aether.domain.environment.EnvironmentRepo
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.binder.cache.CaffeineCacheMetrics
import org.koin.core.annotation.Singleton
import org.slf4j.LoggerFactory
import java.time.Duration
import java.time.OffsetDateTime
import java.util.Optional

private val log = LoggerFactory.getLogger(ApiTokenService::class.java)

@Singleton
class ApiTokenService(
    private val apiTokenRepo: ApiTokenRepo,
    private val environmentRepo: EnvironmentRepo,
    private val auditLog: AuditLog,
    private val transactions: Transactions,
    props: CacheProps,
    meterRegistry: MeterRegistry,
) {

    // Optional so a miss (unknown secret) can be cached, which Caffeine doesn't allow as null
    private val tokenCache: Cache<String, Optional<ApiToken>> = Caffeine.newBuilder()
        .expireAfterWrite(Duration.ofMillis(props.apiTokenTtlMs))
        .maximumSize(props.apiTokenMaxSize)
        .recordStats()
        .build()

    init {
        CaffeineCacheMetrics.monitor(meterRegistry, tokenCache, "aether.api.token")
    }

    suspend fun findAll(): List<ApiToken> {
        log.debug("Finding all API tokens")
        return transactions.inTransaction {
            apiTokenRepo.findAll()
        }
    }

    suspend fun create(command: ApiTokenCreate, actor: Actor): ApiToken {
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
            val created = apiTokenRepo.create(token)
            auditLog.record(actor, AuditAction.API_TOKEN_CREATED, AuditTargetType.API_TOKEN, created.name, created.environment, after = details(created))
            created
        }
    }

    suspend fun delete(id: Long, actor: Actor) {
        log.info("Deleting API token {}", id)
        transactions.inTransaction {
            val token = apiTokenRepo.find(id)
            apiTokenRepo.delete(token)
            auditLog.record(actor, AuditAction.API_TOKEN_REVOKED, AuditTargetType.API_TOKEN, token.name, token.environment, before = details(token))
            token
        }.let { tokenCache.invalidate(it.secret) }
    }

    fun clearCache() {
        tokenCache.invalidateAll()
    }

    // Every SDK request authenticates; unknown secrets are cached too so a misconfigured SDK can't hammer the database
    suspend fun authenticate(secret: String, type: ApiTokenType): ApiToken? {
        val token = tokenCache.getIfPresent(secret) ?: run {
            log.debug("Looking up {} API token", type)
            val found = Optional.ofNullable(transactions.inTransaction { apiTokenRepo.tryFindBySecret(secret) })
            tokenCache.put(secret, found)
            found
        }
        return token.orElse(null)?.takeIf { it.type == type }
    }

    // Never the secret: the audit log is readable by more people than the tokens
    private fun details(token: ApiToken): Map<String, Any> {
        return mapOf("id" to token.id, "name" to token.name, "type" to token.type.name.lowercase(), "environment" to token.environment)
    }
}

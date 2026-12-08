package io.aether.domain.token

interface ApiTokenRepo {
    suspend fun findAll(): List<ApiToken>
    suspend fun findBySecret(secret: String): ApiToken?
    suspend fun create(token: ApiTokenCreate): ApiToken

    /** Returns false when the token does not exist. */
    suspend fun delete(id: Long): Boolean
}

package io.aether.domain.token

interface ApiTokenRepo {
    fun findAll(): List<ApiToken>
    fun find(id: Long): ApiToken
    fun tryFind(id: Long): ApiToken?
    fun tryFindBySecret(secret: String): ApiToken?
    fun create(token: ApiToken): ApiToken
    fun delete(token: ApiToken)
}

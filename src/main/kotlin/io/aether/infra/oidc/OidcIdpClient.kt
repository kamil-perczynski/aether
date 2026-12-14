package io.aether.infra.oidc

import com.fasterxml.jackson.annotation.JsonProperty
import io.github.ktor_batterypack.metrics.http.client.pathPattern
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import io.ktor.server.auth.oidc.OidcProvider
import io.ktor.utils.io.ExperimentalKtorApi
import org.koin.core.annotation.Named
import org.koin.core.annotation.Singleton
import org.slf4j.LoggerFactory
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.readValue
import java.time.Duration

private val log = LoggerFactory.getLogger(OidcIdpClient::class.java)

@OptIn(ExperimentalKtorApi::class)
@Singleton
class OidcIdpClient(
    props: OidcProps,
    private val jsonMapper: JsonMapper,
    @Named("oidc") private val httpClient: HttpClient,
    private val oidcProvider: OidcProvider,
) {

    private val userinfoCache = ExpiringCache<String, OidcUserinfo>(Duration.ofMillis(props.userinfoCacheTtlMs))

    suspend fun fetchUserinfo(accessToken: String): OidcUserinfo {
        userinfoCache.get(accessToken)?.let { return it }
        val userinfo = requestUserinfo(accessToken)
        userinfoCache.put(accessToken, userinfo)
        return userinfo
    }

    private suspend fun requestUserinfo(accessToken: String): OidcUserinfo {
        // From discovery: Cognito's <hosted UI>/oauth2/userInfo, authentik's /application/o/userinfo/
        val userinfoEndpoint = oidcProvider.currentMetadata().userInfoEndpoint
            ?: throw IdpHttpClientException("Identity provider publishes no userinfo_endpoint")
        val response = httpClient.get(userinfoEndpoint) {
            pathPattern(userinfoEndpoint)
            bearerAuth(accessToken)
        }
        val responseBody = response.bodyAsText()

        if (!response.status.isSuccess()) {
            log.error("Failed to fetch userinfo: status={}, body={}", response.status, responseBody)
            throw IdpHttpClientException("Failed to fetch userinfo: status=${response.status}")
        }

        val userinfo = try {
            jsonMapper.readValue<OidcUserinfo>(responseBody)
        } catch (e: Exception) {
            throw IdpHttpClientException("Failed to parse userinfo response: ${e.message}", e)
        }
        if (userinfo.sub.isBlank()) {
            throw IdpHttpClientException("Userinfo response is missing sub claim")
        }
        return userinfo
    }
}

data class OidcUserinfo(
    val sub: String,
    val username: String? = null,
    @JsonProperty("preferred_username") val preferredUsername: String? = null,
    val name: String? = null,
    val email: String? = null,
)

package io.aether.controllers

import io.aether.AetherIT
import io.aether.api.dto.ApiTokenCreateDto
import io.aether.api.dto.ApiTokenDto
import io.aether.domain.TEST_ACTOR
import io.aether.domain.apiTokenCreate
import io.aether.domain.token.ApiTokenService
import io.aether.domain.token.ApiTokenType
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.koin.ktor.plugin.koin

class ApiTokenControllerIT : AetherIT() {

    private val apiTokenService: ApiTokenService = application.koin().get()

    @Test
    fun `should create token in Unleash format`() {
        runTest {
            // when creating a frontend token for production
            val response = httpClient.post("/api/admin/api-tokens") {
                contentType(ContentType.Application.Json)
                setBody(ApiTokenCreateDto(tokenName = "web", type = ApiTokenCreateDto.Type.frontend, environment = "production"))
            }

            // then the secret is scoped to all projects and production and authenticates frontend SDKs
            assertThat(response.status).isEqualTo(HttpStatusCode.Created)
            val token = response.body<ApiTokenDto>()
            assertThat(token.tokenName).isEqualTo("web")
            assertThat(token.type).isEqualTo("frontend")
            assertThat(token.environment).isEqualTo("production")
            assertThat(token.project).isEqualTo("*")
            assertThat(token.secret).matches("\\*:production\\.[0-9a-f]{56}")
            assertThat(apiTokenService.authenticate(token.secret, ApiTokenType.FRONTEND)).isNotNull()
            assertThat(apiTokenService.authenticate(token.secret, ApiTokenType.CLIENT)).isNull()
        }
    }

    @Test
    fun `should return 404 for unknown environment`() {
        runTest {
            // when creating a token for a missing environment
            val response = httpClient.post("/api/admin/api-tokens") {
                contentType(ContentType.Application.Json)
                setBody(ApiTokenCreateDto(tokenName = "web", type = ApiTokenCreateDto.Type.client, environment = "staging"))
            }

            // then it is rejected
            assertThat(response.status).isEqualTo(HttpStatusCode.NotFound)
        }
    }

    @Test
    fun `should return 400 for unknown token type`() {
        runTest {
            // when creating an admin token, which isn't supported
            val response = httpClient.post("/api/admin/api-tokens") {
                contentType(ContentType.Application.Json)
                setBody("""{"tokenName":"ops","type":"admin","environment":"development"}""")
            }

            // then it is rejected
            assertThat(response.status).isEqualTo(HttpStatusCode.BadRequest)
        }
    }

    @Test
    fun `should list tokens newest first`() {
        runTest {
            // given two tokens
            val first = apiTokenService.create(apiTokenCreate(ApiTokenType.CLIENT, "development"), TEST_ACTOR)
            val second = apiTokenService.create(apiTokenCreate(ApiTokenType.FRONTEND, "production"), TEST_ACTOR)

            // when listing
            val response = httpClient.get("/api/admin/api-tokens")

            // then the newer of the two comes first
            assertThat(response.status).isEqualTo(HttpStatusCode.OK)
            val own = response.body<List<ApiTokenDto>>().filter { it.id == first.id || it.id == second.id }
            assertThat(own.map { it.secret }).containsExactly(second.secret, first.secret)
        }
    }

    @Test
    fun `should revoke token`() {
        runTest {
            // given a token
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.CLIENT, "development"), TEST_ACTOR)

            // when revoking it
            val response = httpClient.delete("/api/admin/api-tokens/${token.id}")

            // then it no longer authenticates
            assertThat(response.status).isEqualTo(HttpStatusCode.NoContent)
            assertThat(apiTokenService.authenticate(token.secret, ApiTokenType.CLIENT)).isNull()
            assertThat(httpClient.delete("/api/admin/api-tokens/${token.id}").status).isEqualTo(HttpStatusCode.NotFound)
        }
    }

    @Test
    fun `should return 400 for invalid token id`() {
        runTest {
            // when revoking a non-numeric id
            val response = httpClient.delete("/api/admin/api-tokens/abc")

            // then it is rejected
            assertThat(response.status).isEqualTo(HttpStatusCode.BadRequest)
        }
    }
}

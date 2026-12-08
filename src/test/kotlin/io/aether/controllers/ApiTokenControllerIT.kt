package io.aether.controllers

import io.aether.AetherIT
import io.aether.domain.token.ApiTokenType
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

class ApiTokenControllerIT : AetherIT() {

    @Test
    fun `should create token in Unleash format`() = runTest {
        // when creating a frontend token for production
        val response = httpClient.post("/api/admin/api-tokens") {
            contentType(ContentType.Application.Json)
            setBody("""{"tokenName":"web","type":"frontend","environment":"production"}""")
        }

        // then the secret is scoped to all projects and production
        assertThat(response.status).isEqualTo(HttpStatusCode.Created)
        val body = json(response)
        assertThat(body["tokenName"].asString()).isEqualTo("web")
        assertThat(body["type"].asString()).isEqualTo("frontend")
        assertThat(body["environment"].asString()).isEqualTo("production")
        assertThat(body["project"].asString()).isEqualTo("*")
        assertThat(body["secret"].asString()).matches("\\*:production\\.[0-9a-f]{56}")
        assertThat(apiTokenRepo.findBySecret(body["secret"].asString())!!.type).isEqualTo(ApiTokenType.FRONTEND)
    }

    @Test
    fun `should return 404 for unknown environment`() = runTest {
        // when creating a token for a missing environment
        val response = httpClient.post("/api/admin/api-tokens") {
            contentType(ContentType.Application.Json)
            setBody("""{"tokenName":"web","type":"client","environment":"staging"}""")
        }

        // then it is rejected
        assertThat(response.status).isEqualTo(HttpStatusCode.NotFound)
    }

    @Test
    fun `should return 400 for unknown token type`() = runTest {
        // when creating an admin token, which isn't supported
        val response = httpClient.post("/api/admin/api-tokens") {
            contentType(ContentType.Application.Json)
            setBody("""{"tokenName":"ops","type":"admin","environment":"development"}""")
        }

        // then it is rejected
        assertThat(response.status).isEqualTo(HttpStatusCode.BadRequest)
    }

    @Test
    fun `should list tokens newest first`() = runTest {
        // given two tokens
        val first = createToken(ApiTokenType.CLIENT, "development")
        val second = createToken(ApiTokenType.FRONTEND, "production")

        // when listing
        val response = httpClient.get("/api/admin/api-tokens")

        // then the newer of the two comes first
        assertThat(response.status).isEqualTo(HttpStatusCode.OK)
        val own = json(response).values().map { it["secret"].asString() }.filter { it == first || it == second }
        assertThat(own).containsExactly(second, first)
    }

    @Test
    fun `should revoke token`() = runTest {
        // given a token
        val secret = createToken(ApiTokenType.CLIENT, "development")
        val id = apiTokenRepo.findBySecret(secret)!!.id

        // when revoking it
        val response = httpClient.delete("/api/admin/api-tokens/$id")

        // then it no longer authenticates
        assertThat(response.status).isEqualTo(HttpStatusCode.NoContent)
        assertThat(apiTokenRepo.findBySecret(secret)).isNull()
        assertThat(httpClient.delete("/api/admin/api-tokens/$id").status).isEqualTo(HttpStatusCode.NotFound)
    }

    @Test
    fun `should return 400 for invalid token id`() = runTest {
        // when revoking a non-numeric id
        val response = httpClient.delete("/api/admin/api-tokens/abc")

        // then it is rejected
        assertThat(response.status).isEqualTo(HttpStatusCode.BadRequest)
    }
}

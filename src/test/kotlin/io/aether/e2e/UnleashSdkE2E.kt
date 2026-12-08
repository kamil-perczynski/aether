package io.aether.e2e

import io.aether.AetherIT
import io.aether.api.dto.ApiTokenCreateDto
import io.aether.api.dto.ApiTokenDto
import io.aether.api.dto.FeatureCreateDto
import io.aether.domain.uniqueName
import io.getunleash.DefaultUnleash
import io.getunleash.Unleash
import io.getunleash.util.UnleashConfig
import io.ktor.client.call.body
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.nio.file.Files

class UnleashSdkE2E : AetherIT() {

    @Test
    fun `should read toggles created in aether with the Unleash SDK`() {
        runBlocking {
            // given a development client token and two toggles, only one of them on in development
            val token = createTokenViaApi("client", "development")
            val enabled = createFeatureViaApi(uniqueName("e2e.enabled"))
            val disabled = createFeatureViaApi(uniqueName("e2e.disabled"))
            switchViaApi(enabled, "development", "on")

            // when the SDK starts and synchronizes
            val unleash = startSdk(token)

            try {
                // then it sees the toggle states of development
                assertThat(unleash.isEnabled(enabled)).isTrue()
                assertThat(unleash.isEnabled(disabled)).isFalse()
                assertThat(unleash.isEnabled(uniqueName("e2e.never-created"))).isFalse()
                assertThat(unleash.more().featureToggleNames).contains(enabled, disabled)
            } finally {
                unleash.shutdown()
            }
        }
    }

    @Test
    fun `should pick up toggle changes on the next poll`() {
        runBlocking {
            // given a running SDK and a toggle that is off
            val token = createTokenViaApi("client", "development")
            val name = createFeatureViaApi(uniqueName("e2e.live"))
            val unleash = startSdk(token)

            try {
                assertThat(unleash.isEnabled(name)).isFalse()

                // when the toggle is turned on in Aether
                switchViaApi(name, "development", "on")

                // then the SDK sees it on after polling
                awaitUntil { unleash.isEnabled(name) }

                // when it is turned off again
                switchViaApi(name, "development", "off")

                // then the SDK sees it off
                awaitUntil { !unleash.isEnabled(name) }
            } finally {
                unleash.shutdown()
            }
        }
    }

    @Test
    fun `should evaluate toggles for the environment of the token`() {
        runBlocking {
            // given a toggle on only in production, and SDKs with a development and a production token
            val name = createFeatureViaApi(uniqueName("e2e.prod-only"))
            switchViaApi(name, "production", "on")
            val development = startSdk(createTokenViaApi("client", "development"))
            val production = startSdk(createTokenViaApi("client", "production"))

            try {
                // then only the production SDK sees it on
                assertThat(development.isEnabled(name)).isFalse()
                assertThat(production.isEnabled(name)).isTrue()
            } finally {
                development.shutdown()
                production.shutdown()
            }
        }
    }

    private suspend fun createTokenViaApi(type: String, environment: String): String {
        val response = httpClient.post("/api/admin/api-tokens") {
            contentType(ContentType.Application.Json)
            setBody(ApiTokenCreateDto(uniqueName("e2e"), ApiTokenCreateDto.Type.valueOf(type), environment))
        }
        assertThat(response.status).isEqualTo(HttpStatusCode.Created)
        return response.body<ApiTokenDto>().secret
    }

    private suspend fun createFeatureViaApi(name: String): String {
        val response = httpClient.post("/api/admin/features") {
            contentType(ContentType.Application.Json)
            setBody(FeatureCreateDto(name = name))
        }
        assertThat(response.status).isEqualTo(HttpStatusCode.Created)
        return name
    }

    private suspend fun switchViaApi(name: String, environment: String, state: String) {
        val response = httpClient.post("/api/admin/features/$name/environments/$environment/$state")
        assertThat(response.status).isEqualTo(HttpStatusCode.OK)
    }

    private fun startSdk(token: String): Unleash {
        val config = UnleashConfig.builder()
            .appName("aether-e2e")
            .instanceId(uniqueName("instance"))
            .unleashAPI("$baseUrl/api/")
            .customHttpHeader("Authorization", token)
            // Fail the test rather than fall back to a stale backup when Aether can't be read
            .backupFile(Files.createTempFile("unleash-backup", ".json").toString())
            .synchronousFetchOnInitialisation(true)
            .fetchTogglesInterval(1)
            .disableMetrics()
            .build()
        return DefaultUnleash(config)
    }

    private fun awaitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "Condition not met within 10s" }
            Thread.sleep(100)
        }
    }
}

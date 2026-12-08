package io.aether.e2e

import io.aether.AetherIT
import io.aether.api.dto.ApiTokenCreateDto
import io.aether.api.dto.ApiTokenDto
import io.aether.api.dto.FeatureCreateDto
import io.aether.api.dto.FeatureUsageDto
import io.aether.api.dto.FrontendTogglesDto
import io.aether.domain.uniqueName
import io.getunleash.DefaultUnleash
import io.getunleash.Unleash
import io.getunleash.UnleashContext
import io.getunleash.util.UnleashConfig
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.net.URLEncoder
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

    @Test
    fun `should evaluate strategies and variants exactly like the Unleash SDK`() {
        runBlocking {
            // given a toggle on in development with three strategies and toggle variants with an override
            val name = createFeatureViaApi(uniqueName("e2e.parity"))
            switchViaApi(name, "development", "on")
            addStrategyViaApi(
                name,
                """
                {"name": "flexibleRollout", "parameters": {"rollout": "50", "stickiness": "userId"},
                 "constraints": [{"contextName": "country", "operator": "IN", "values": ["PL", "CZ"]}],
                 "variants": [{"name": "red", "weightType": "variable", "payload": {"type": "string", "value": "#f00"}},
                              {"name": "blue", "weightType": "fix", "weight": 250}]}
                """
            )
            addStrategyViaApi(name, """{"name": "userWithId", "parameters": {"userIds": "user-7, user-8, user-9"}}""")
            addStrategyViaApi(
                name,
                """
                {"name": "default", "constraints": [
                  {"contextName": "version", "operator": "SEMVER_GT", "value": "2.0.0"},
                  {"contextName": "age", "operator": "NUM_GTE", "value": "18"},
                  {"contextName": "email", "operator": "STR_ENDS_WITH", "values": ["@EXAMPLE.com"], "caseInsensitive": true, "inverted": true}
                ]}
                """
            )
            setVariantsViaApi(
                name,
                """
                {"variants": [
                  {"name": "a", "weightType": "fix", "weight": 300, "stickiness": "userId"},
                  {"name": "b", "weightType": "variable", "payload": {"type": "json", "value": "{\"b\": true}"}},
                  {"name": "c", "weightType": "variable", "overrides": [{"contextName": "userId", "values": ["user-8"]}]}
                ]}
                """
            )
            val frontendToken = createTokenViaApi("frontend", "development")
            val unleash = startSdk(createTokenViaApi("client", "development"))

            try {
                // when the SDK and Aether's frontend API evaluate the same 400 contexts
                val countries = listOf("PL", "DE", "CZ", "US")
                val versions = listOf("1.9.0", "2.0.0", "2.0.1-beta.1", "2.1.0")
                val emails = listOf("someone@example.com", "someone@other.org")
                val mismatches = mutableListOf<String>()
                var enabledCount = 0
                val seenVariants = mutableSetOf<String>()
                for (i in 1..400) {
                    val properties = mapOf(
                        "country" to countries[i % countries.size],
                        "version" to versions[(i / 4) % versions.size],
                        "age" to (10 + i % 20).toString(),
                        "email" to emails[(i / 3) % emails.size],
                    )
                    val context = UnleashContext.builder().userId("user-$i").apply {
                        properties.forEach { (key, value) -> addProperty(key, value) }
                    }.build()
                    val sdkEnabled = unleash.isEnabled(name, context)
                    val sdkVariant = unleash.getVariant(name, context)
                    val sdkResult = Triple(sdkEnabled, if (sdkEnabled) sdkVariant.name else "disabled", sdkVariant.payload.map { it.value }.orElse(null))

                    val query = (mapOf("userId" to "user-$i") + properties.mapKeys { "properties[${it.key}]" })
                        .entries.joinToString("&") { "${encode(it.key)}=${encode(it.value)}" }
                    val toggle = anonymousHttpClient.get("/api/frontend?$query") {
                        header(HttpHeaders.Authorization, frontendToken)
                    }.body<FrontendTogglesDto>().toggles.singleOrNull { it.name == name }
                    val aetherResult = Triple(toggle != null, toggle?.variant?.name ?: "disabled", toggle?.variant?.payload?.value)

                    if (sdkEnabled) enabledCount++
                    seenVariants += sdkResult.second
                    if (sdkResult != aetherResult) {
                        mismatches += "user-$i $properties: SDK $sdkResult, Aether $aetherResult"
                    }
                }

                // then every answer matches, and every strategy and variant was actually exercised
                assertThat(mismatches).isEmpty()
                assertThat(enabledCount).isBetween(40, 360)
                assertThat(seenVariants).containsExactlyInAnyOrder("disabled", "red", "blue", "a", "b", "c")
            } finally {
                unleash.shutdown()
            }
        }
    }

    private suspend fun addStrategyViaApi(name: String, json: String) {
        val response = httpClient.post("/api/admin/features/$name/environments/development/strategies") {
            contentType(ContentType.Application.Json)
            setBody(json.trimIndent())
        }
        assertThat(response.status).isEqualTo(HttpStatusCode.Created)
    }

    private suspend fun setVariantsViaApi(name: String, json: String) {
        val response = httpClient.put("/api/admin/features/$name/environments/development/variants") {
            contentType(ContentType.Application.Json)
            setBody(json.trimIndent())
        }
        assertThat(response.status).isEqualTo(HttpStatusCode.OK)
    }

    private fun encode(value: String): String {
        return URLEncoder.encode(value, Charsets.UTF_8)
    }

    @Test
    fun `should record metrics sent by the Unleash SDK`() {
        runBlocking {
            // given a toggle on in development and an SDK that reports metrics every second
            val name = createFeatureViaApi(uniqueName("e2e.metrics"))
            switchViaApi(name, "development", "on")
            val unleash = startSdk(createTokenViaApi("client", "development"), sendMetrics = true)

            try {
                // when the application evaluates it
                repeat(5) { unleash.isEnabled(name) }

                // then Aether shows the evaluations once the SDK has reported them
                awaitUntil {
                    runBlocking {
                        httpClient.get("/api/admin/features/$name/usage").body<FeatureUsageDto>()
                            .environments.single { it.environment == "development" }.last24h.yes >= 5
                    }
                }
                val usage = httpClient.get("/api/admin/features/$name/usage").body<FeatureUsageDto>()
                assertThat(usage.apps.map { it.appName }).containsExactly("aether-e2e")
            } finally {
                unleash.shutdown()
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
        return startSdk(token, sendMetrics = false)
    }

    private fun startSdk(token: String, sendMetrics: Boolean): Unleash {
        val builder = UnleashConfig.builder()
            .appName("aether-e2e")
            .instanceId(uniqueName("instance"))
            .unleashAPI("$baseUrl/api/")
            .customHttpHeader("Authorization", token)
            // Fail the test rather than fall back to a stale backup when Aether can't be read
            .backupFile(Files.createTempFile("unleash-backup", ".json").toString())
            .synchronousFetchOnInitialisation(true)
            .fetchTogglesInterval(1)
        if (sendMetrics) {
            builder.sendMetricsInterval(1)
        } else {
            builder.disableMetrics()
        }
        return DefaultUnleash(builder.build())
    }

    private fun awaitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "Condition not met within 10s" }
            Thread.sleep(100)
        }
    }
}

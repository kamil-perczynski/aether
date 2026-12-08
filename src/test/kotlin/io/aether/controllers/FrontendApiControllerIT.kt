package io.aether.controllers

import io.aether.AetherIT
import io.aether.api.dto.FrontendToggleDto
import io.aether.api.dto.FrontendTogglesDto
import io.aether.api.dto.FrontendVariantDto
import io.aether.api.dto.VariantPayloadDto
import io.aether.domain.TEST_ACTOR
import io.aether.domain.apiTokenCreate
import io.aether.domain.constraint
import io.aether.domain.feature.ConstraintOperator
import io.aether.domain.feature.FeatureService
import io.aether.domain.feature.StrategyNames
import io.aether.domain.feature.VariantOverride
import io.aether.domain.feature.VariantPayload
import io.aether.domain.featureCreate
import io.aether.domain.strategyWrite
import io.aether.domain.token.ApiTokenService
import io.aether.domain.token.ApiTokenType
import io.aether.domain.variantWrite
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.options
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.koin.ktor.plugin.koin

class FrontendApiControllerIT : AetherIT() {

    private val featureService: FeatureService = application.koin().get()
    private val apiTokenService: ApiTokenService = application.koin().get()

    @Test
    fun `should return only toggles enabled in token environment`() {
        runTest {
            // given toggles in different states and a production frontend token
            val prodOnly = featureService.create(featureCreate(), TEST_ACTOR)
            featureService.setEnabled(prodOnly.name, "production", true, TEST_ACTOR)
            val devOnly = featureService.create(featureCreate(), TEST_ACTOR)
            featureService.setEnabled(devOnly.name, "development", true, TEST_ACTOR)
            val off = featureService.create(featureCreate(), TEST_ACTOR)
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.FRONTEND, "production"), TEST_ACTOR)
            val own = setOf(prodOnly.name, devOnly.name, off.name)

            // when a frontend SDK fetches toggles with GET and POST
            val get = anonymousHttpClient.get("/api/frontend") { header(HttpHeaders.Authorization, token.secret) }
            val post = anonymousHttpClient.post("/api/frontend") { header(HttpHeaders.Authorization, token.secret) }

            // then of the three only the production toggle is returned, with the disabled variant
            assertThat(get.status).isEqualTo(HttpStatusCode.OK)
            assertThat(get.body<FrontendTogglesDto>().toggles.filter { it.name in own }).containsExactly(
                FrontendToggleDto(
                    name = prodOnly.name,
                    enabled = true,
                    variant = FrontendVariantDto(name = "disabled", enabled = false, featureEnabled = true),
                    impressionData = false,
                )
            )
            assertThat(post.status).isEqualTo(HttpStatusCode.OK)
            assertThat(post.body<FrontendTogglesDto>().toggles.filter { it.name in own }.map { it.name })
                .containsExactly(prodOnly.name)
        }
    }

    @Test
    fun `should evaluate strategies for the context in query parameters`() {
        runTest {
            // given a toggle on in development for alice, and for anyone in Poland
            val feature = featureService.create(featureCreate(), TEST_ACTOR)
            featureService.setEnabled(feature.name, "development", true, TEST_ACTOR)
            featureService.addStrategy(feature.name, "development", strategyWrite(StrategyNames.USER_WITH_ID, mapOf("userIds" to "alice")), TEST_ACTOR)
            featureService.addStrategy(
                feature.name,
                "development",
                strategyWrite(StrategyNames.DEFAULT, constraints = listOf(constraint("country", ConstraintOperator.IN, listOf("PL")))),
                TEST_ACTOR,
            )
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.FRONTEND, "development"), TEST_ACTOR)

            // when alice, bob, bob from Poland and an anonymous user with a top-level country ask
            val names = listOf("userId=alice", "userId=bob", "userId=bob&properties%5Bcountry%5D=PL", "country=PL").map { query ->
                anonymousHttpClient.get("/api/frontend?$query") { header(HttpHeaders.Authorization, token.secret) }
                    .body<FrontendTogglesDto>().toggles.map { it.name }
            }

            // then everyone but plain bob gets it
            assertThat(names.map { feature.name in it }).containsExactly(true, false, true, true)
        }
    }

    @Test
    fun `should evaluate the context in a POST body and return the variant payload`() {
        runTest {
            // given a toggle on in development for the enterprise plan, with a variant forced for user vip
            val feature = featureService.create(featureCreate(), TEST_ACTOR)
            featureService.setEnabled(feature.name, "development", true, TEST_ACTOR)
            featureService.addStrategy(
                feature.name,
                "development",
                strategyWrite(StrategyNames.DEFAULT, constraints = listOf(constraint("plan", ConstraintOperator.STR_STARTS_WITH, listOf("enter"), caseInsensitive = true))),
                TEST_ACTOR,
            )
            featureService.setVariants(
                feature.name,
                "development",
                listOf(
                    variantWrite("standard"),
                    variantWrite("gold", weight = 0, payload = VariantPayload("json", """{"tier":3}"""), overrides = listOf(VariantOverride("userId", listOf("vip")))),
                ),
                TEST_ACTOR,
            )
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.FRONTEND, "development"), TEST_ACTOR)

            // when a frontend SDK posts contexts for vip and a free-plan user
            val vip = anonymousHttpClient.post("/api/frontend") {
                header(HttpHeaders.Authorization, token.secret)
                contentType(ContentType.Application.Json)
                setBody("""{"context":{"userId":"vip","properties":{"plan":"Enterprise"}}}""")
            }.body<FrontendTogglesDto>().toggles
            val free = anonymousHttpClient.post("/api/frontend") {
                header(HttpHeaders.Authorization, token.secret)
                contentType(ContentType.Application.Json)
                setBody("""{"context":{"userId":"someone","properties":{"plan":"free"}}}""")
            }.body<FrontendTogglesDto>().toggles

            // then vip gets the toggle with the gold payload, the free user doesn't get it
            assertThat(vip.single { it.name == feature.name }.variant).isEqualTo(
                FrontendVariantDto(name = "gold", enabled = true, featureEnabled = true, payload = VariantPayloadDto("json", """{"tier":3}"""))
            )
            assertThat(free.map { it.name }).doesNotContain(feature.name)
        }
    }

    @Test
    fun `should use the caller address unless the context names one`() {
        runTest {
            // given a toggle on in development for loopback addresses only
            val feature = featureService.create(featureCreate(), TEST_ACTOR)
            featureService.setEnabled(feature.name, "development", true, TEST_ACTOR)
            featureService.addStrategy(feature.name, "development", strategyWrite(StrategyNames.REMOTE_ADDRESS, mapOf("IPs" to "127.0.0.0/8, ::1/128")), TEST_ACTOR)
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.FRONTEND, "development"), TEST_ACTOR)

            // when asking from this machine, and on behalf of a remote address
            val local = anonymousHttpClient.get("/api/frontend") { header(HttpHeaders.Authorization, token.secret) }
                .body<FrontendTogglesDto>().toggles.map { it.name }
            val remote = anonymousHttpClient.get("/api/frontend?remoteAddress=203.0.113.9") { header(HttpHeaders.Authorization, token.secret) }
                .body<FrontendTogglesDto>().toggles.map { it.name }

            // then only the local call gets it
            assertThat(local).contains(feature.name)
            assertThat(remote).doesNotContain(feature.name)
        }
    }

    @Test
    fun `should return 401 for client token`() {
        runTest {
            // given a client token
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.CLIENT, "production"), TEST_ACTOR)

            // when it is used on the frontend API
            val response = anonymousHttpClient.get("/api/frontend") { header(HttpHeaders.Authorization, token.secret) }

            // then it is rejected
            assertThat(response.status).isEqualTo(HttpStatusCode.Unauthorized)
        }
    }

    @Test
    fun `should allow cross-origin calls from browsers`() {
        runTest {
            // given a frontend token
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.FRONTEND, "development"), TEST_ACTOR)

            // when a browser sends a preflight and then the request from another origin
            val preflight = anonymousHttpClient.options("/api/frontend") {
                header(HttpHeaders.Origin, "https://shop.example.com")
                header(HttpHeaders.AccessControlRequestMethod, "GET")
                header(HttpHeaders.AccessControlRequestHeaders, "authorization,unleash-appname")
            }
            val request = anonymousHttpClient.get("/api/frontend") {
                header(HttpHeaders.Origin, "https://shop.example.com")
                header(HttpHeaders.Authorization, token.secret)
            }

            // then both are allowed
            assertThat(preflight.status).isEqualTo(HttpStatusCode.OK)
            assertThat(preflight.headers[HttpHeaders.AccessControlAllowOrigin]).isEqualTo("*")
            assertThat(request.status).isEqualTo(HttpStatusCode.OK)
            assertThat(request.headers[HttpHeaders.AccessControlAllowOrigin]).isEqualTo("*")
        }
    }

    @Test
    fun `should accept frontend SDK registration and metrics`() {
        runTest {
            // given a frontend token
            val token = apiTokenService.create(apiTokenCreate(ApiTokenType.FRONTEND, "development"), TEST_ACTOR)

            // when the SDK registers and sends metrics, and then sends an empty body
            val register = anonymousHttpClient.post("/api/frontend/client/register") {
                header(HttpHeaders.Authorization, token.secret)
                contentType(ContentType.Application.Json)
                setBody("""{"appName":"web","instanceId":"browser-1","sdkVersion":"unleash-proxy-client:3.7.0"}""")
            }
            val metrics = anonymousHttpClient.post("/api/frontend/client/metrics") {
                header(HttpHeaders.Authorization, token.secret)
                contentType(ContentType.Application.Json)
                setBody("""{"appName":"web","instanceId":"browser-1","bucket":{"start":"2026-12-08T00:00:00Z","stop":"2026-12-08T00:01:00Z","toggles":{}}}""")
            }
            val empty = anonymousHttpClient.post("/api/frontend/client/metrics") { header(HttpHeaders.Authorization, token.secret) }

            // then both are accepted and the empty one is a bad request, as in Unleash
            assertThat(register.status).isEqualTo(HttpStatusCode.Accepted)
            assertThat(metrics.status).isEqualTo(HttpStatusCode.Accepted)
            assertThat(empty.status).isEqualTo(HttpStatusCode.BadRequest)
        }
    }
}

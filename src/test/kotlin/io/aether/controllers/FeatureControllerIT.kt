package io.aether.controllers

import io.aether.AetherIT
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

class FeatureControllerIT : AetherIT() {

    @Test
    fun `should create toggle disabled in every environment`() = runTest {
        // given a fresh toggle name
        val name = uniqueName("checkout.new-flow")

        // when creating the toggle
        val response = httpClient.post("/api/admin/features") {
            contentType(ContentType.Application.Json)
            setBody("""{"name":"$name","type":"kill-switch","description":"New checkout"}""")
        }

        // then it is created off everywhere
        assertThat(response.status).isEqualTo(HttpStatusCode.Created)
        val body = json(response)
        assertThat(body["name"].asString()).isEqualTo(name)
        assertThat(body["type"].asString()).isEqualTo("kill-switch")
        assertThat(body["description"].asString()).isEqualTo("New checkout")
        assertThat(body["project"].asString()).isEqualTo("default")
        assertThat(body["environments"].values().map { it["name"].asString() to it["enabled"].asBoolean() })
            .containsExactly("development" to false, "production" to false)
    }

    @Test
    fun `should default type to release`() = runTest {
        // given a fresh toggle name
        val name = uniqueName("dark-mode")

        // when creating the toggle without a type
        val response = httpClient.post("/api/admin/features") {
            contentType(ContentType.Application.Json)
            setBody("""{"name":"$name"}""")
        }

        // then it is a release toggle
        assertThat(response.status).isEqualTo(HttpStatusCode.Created)
        assertThat(json(response)["type"].asString()).isEqualTo("release")
    }

    @Test
    fun `should return 422 when toggle name is taken`() = runTest {
        // given an existing toggle
        val name = createFeature(uniqueName("dark-mode")).name

        // when creating it again
        val response = httpClient.post("/api/admin/features") {
            contentType(ContentType.Application.Json)
            setBody("""{"name":"$name"}""")
        }

        // then it is rejected
        assertThat(response.status).isEqualTo(HttpStatusCode.UnprocessableEntity)
        assertThat(json(response)["type"].asString()).isEqualTo("FEATURE_EXISTS")
    }

    @Test
    fun `should return 400 for invalid toggle name`() = runTest {
        // when creating a toggle with spaces in the name
        val response = httpClient.post("/api/admin/features") {
            contentType(ContentType.Application.Json)
            setBody("""{"name":"dark mode"}""")
        }

        // then validation fails on the name
        assertThat(response.status).isEqualTo(HttpStatusCode.BadRequest)
        assertThat(json(response)["validation"].has("name")).isTrue()
    }

    @Test
    fun `should return 400 for unknown toggle type`() = runTest {
        // when creating a toggle with an unsupported type
        val response = httpClient.post("/api/admin/features") {
            contentType(ContentType.Application.Json)
            setBody("""{"name":"${uniqueName("dark-mode")}","type":"gradual"}""")
        }

        // then it is rejected
        assertThat(response.status).isEqualTo(HttpStatusCode.BadRequest)
    }

    @Test
    fun `should list toggles alphabetically with environments`() = runTest {
        // given two toggles sharing a unique prefix
        val prefix = uniqueName("list")
        createFeature("$prefix-zeta")
        createFeature("$prefix-alpha", "production")

        // when listing
        val response = httpClient.get("/api/admin/features")

        // then both are returned in name order alongside the environments
        assertThat(response.status).isEqualTo(HttpStatusCode.OK)
        val body = json(response)
        assertThat(body["environments"].values().map { it["name"].asString() }).containsExactly("development", "production")
        val own = body["features"].values().filter { it["name"].asString().startsWith(prefix) }
        assertThat(own.map { it["name"].asString() }).containsExactly("$prefix-alpha", "$prefix-zeta")
        assertThat(own[0]["environments"][1]["enabled"].asBoolean()).isTrue()
    }

    @Test
    fun `should turn toggle on and off per environment`() = runTest {
        // given a toggle
        val name = createFeature(uniqueName("dark-mode")).name

        // when turning it on in development
        val on = httpClient.post("/api/admin/features/$name/environments/development/on")

        // then only development is on
        assertThat(on.status).isEqualTo(HttpStatusCode.OK)
        assertThat(json(on)["environments"].values().map { it["enabled"].asBoolean() }).containsExactly(true, false)

        // when turning it off again
        val off = httpClient.post("/api/admin/features/$name/environments/development/off")

        // then it is off everywhere
        assertThat(json(off)["environments"].values().map { it["enabled"].asBoolean() }).containsExactly(false, false)
        assertThat(featureRepo.find(name)!!.isEnabledIn("development")).isFalse()
    }

    @Test
    fun `should return 404 when toggling unknown toggle or environment`() = runTest {
        // given a toggle
        val name = createFeature(uniqueName("dark-mode")).name

        // when toggling a missing toggle, a missing environment, or using an unknown state
        val missingFeature = httpClient.post("/api/admin/features/${uniqueName("missing")}/environments/development/on")
        val missingEnvironment = httpClient.post("/api/admin/features/$name/environments/staging/on")
        val unknownState = httpClient.post("/api/admin/features/$name/environments/development/maybe")

        // then each is 404
        assertThat(missingFeature.status).isEqualTo(HttpStatusCode.NotFound)
        assertThat(missingEnvironment.status).isEqualTo(HttpStatusCode.NotFound)
        assertThat(json(missingEnvironment)["entity_type"].asString()).isEqualTo("Environment")
        assertThat(unknownState.status).isEqualTo(HttpStatusCode.NotFound)
    }

    @Test
    fun `should get toggle by name`() = runTest {
        // given a toggle on in production
        val name = createFeature(uniqueName("dark-mode"), "production").name

        // when fetching it
        val response = httpClient.get("/api/admin/features/$name")

        // then it is returned with its state
        assertThat(response.status).isEqualTo(HttpStatusCode.OK)
        assertThat(json(response)["environments"].values().map { it["enabled"].asBoolean() }).containsExactly(false, true)
    }

    @Test
    fun `should return 404 for unknown toggle`() = runTest {
        // when fetching a toggle that was never created
        val response = httpClient.get("/api/admin/features/${uniqueName("missing")}")

        // then it is 404
        assertThat(response.status).isEqualTo(HttpStatusCode.NotFound)
    }

    @Test
    fun `should delete toggle`() = runTest {
        // given a toggle that is on
        val name = createFeature(uniqueName("dark-mode"), "development").name

        // when deleting it
        val response = httpClient.delete("/api/admin/features/$name")

        // then it is gone
        assertThat(response.status).isEqualTo(HttpStatusCode.NoContent)
        assertThat(featureRepo.find(name)).isNull()
        assertThat(httpClient.delete("/api/admin/features/$name").status).isEqualTo(HttpStatusCode.NotFound)
    }

    @Test
    fun `should list environments in display order`() = runTest {
        // when listing environments
        val response = httpClient.get("/api/admin/environments")

        // then the seeded environments are returned
        assertThat(response.status).isEqualTo(HttpStatusCode.OK)
        assertThat(json(response).values().map { it["name"].asString() }).containsExactly("development", "production")
    }
}

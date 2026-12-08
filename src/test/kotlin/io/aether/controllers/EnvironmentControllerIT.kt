package io.aether.controllers

import io.aether.AetherIT
import io.aether.api.dto.EnvironmentDto
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class EnvironmentControllerIT : AetherIT() {

    @Test
    fun `should list environments in display order`() {
        runTest {
            // when listing environments
            val response = httpClient.get("/api/admin/environments")

            // then the seeded environments are returned
            assertThat(response.status).isEqualTo(HttpStatusCode.OK)
            assertThat(response.body<List<EnvironmentDto>>()).containsExactly(
                EnvironmentDto(name = "development", type = "development", sortOrder = 1),
                EnvironmentDto(name = "production", type = "production", sortOrder = 2),
            )
        }
    }
}

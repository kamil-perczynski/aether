package io.aether.domain.token

import java.security.SecureRandom
import java.time.OffsetDateTime
import java.util.HexFormat

enum class ApiTokenType { CLIENT, FRONTEND }

data class ApiToken(
    val id: Long,
    val name: String,
    val type: ApiTokenType,
    val environment: String,
    val secret: String,
    val createdAt: OffsetDateTime,
) {
    /** Tokens are not project-scoped yet: every token sees all projects, like Unleash's `*` tokens. */
    val project: String get() = ALL_PROJECTS

    companion object {
        const val ALL_PROJECTS = "*"
        private val random = SecureRandom()

        /** Unleash token format: `<project>:<environment>.<random>`. */
        fun generateSecret(environment: String): String {
            val bytes = ByteArray(28).also(random::nextBytes)
            return "$ALL_PROJECTS:$environment.${HexFormat.of().formatHex(bytes)}"
        }
    }
}

data class ApiTokenCreate(
    val name: String,
    val type: ApiTokenType,
    val environment: String,
)

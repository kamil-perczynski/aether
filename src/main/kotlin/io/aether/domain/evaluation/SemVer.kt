package io.aether.domain.evaluation

private val SEMVER = Regex(
    """^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(?:-([0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*))?(?:\+[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*)?$"""
)

/** Semantic version ordering as defined by semver.org; build metadata is ignored. */
data class SemVer(
    val major: Long,
    val minor: Long,
    val patch: Long,
    val preRelease: List<String>,
) : Comparable<SemVer> {

    override fun compareTo(other: SemVer): Int {
        return compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })
            .takeIf { it != 0 }
            ?: comparePreRelease(preRelease, other.preRelease)
    }

    companion object {
        fun parse(text: String): SemVer? {
            val match = SEMVER.matchEntire(text.trim()) ?: return null
            val (major, minor, patch, preRelease) = match.destructured
            return SemVer(
                major = major.toLongOrNull() ?: return null,
                minor = minor.toLongOrNull() ?: return null,
                patch = patch.toLongOrNull() ?: return null,
                preRelease = if (preRelease.isEmpty()) emptyList() else preRelease.split("."),
            )
        }

        // A release ranks above its pre-releases; numeric identifiers rank below alphanumeric ones
        private fun comparePreRelease(left: List<String>, right: List<String>): Int {
            if (left.isEmpty() || right.isEmpty()) {
                return right.size.compareTo(left.size).coerceIn(-1, 1)
            }
            for (i in 0 until minOf(left.size, right.size)) {
                val result = compareIdentifier(left[i], right[i])
                if (result != 0) {
                    return result
                }
            }
            return left.size.compareTo(right.size)
        }

        private fun compareIdentifier(left: String, right: String): Int {
            val leftNumber = left.toBigIntegerOrNull()
            val rightNumber = right.toBigIntegerOrNull()
            return when {
                leftNumber != null && rightNumber != null -> leftNumber.compareTo(rightNumber)
                leftNumber != null -> -1
                rightNumber != null -> 1
                else -> left.compareTo(right)
            }
        }
    }
}

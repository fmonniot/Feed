/**
 * Maps a Feed version name (as produced by `scripts/version.sh`) to an Android
 * `versionCode`.
 *
 * Android refuses to install an update whose `versionCode` is lower than the
 * installed one, and update tools such as Obtainium rely on it increasing with
 * every release, so it is derived from the semantic version:
 * `major * 1_000_000 + minor * 1_000 + patch` (e.g. `0.11.7` → `11007`).
 *
 * - Dev builds (`1.2.3-5-gabcdef`) use their base version's code.
 * - The no-tag fallback `0.0.0-dev` maps to `1`, the minimum valid code.
 * - Anything else fails loudly rather than shipping a bogus code.
 */
fun versionCodeFor(versionName: String): Int {
    val match = SEMVER_PREFIX.find(versionName)
        ?: throw IllegalArgumentException("Cannot derive versionCode from version name '$versionName'")
    val (major, minor, patch) = match.destructured.toList().map { it.toInt() }
    require(minor < 1_000 && patch < 1_000) {
        "minor and patch must be < 1000 to fit the versionCode scheme, got '$versionName'"
    }
    require(major <= MAX_MAJOR) {
        "major must be <= $MAX_MAJOR to stay under Android's versionCode limit, got '$versionName'"
    }
    return maxOf(1, major * 1_000_000 + minor * 1_000 + patch)
}

private val SEMVER_PREFIX = Regex("""^(\d+)\.(\d+)\.(\d+)(?:-.*)?$""")

// Android caps versionCode at 2_100_000_000.
private const val MAX_MAJOR = 2_099

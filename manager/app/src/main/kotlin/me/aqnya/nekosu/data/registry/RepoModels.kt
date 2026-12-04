package me.aqnya.nekosu.data.registry

data class RepoAuthor(
    val name: String,
    val url: String?,
)

data class RepoModule(
    val id: String,
    val name: String,
    val summary: String,
    val authors: List<RepoAuthor>,
    val tags: List<String>,
    val metamodule: Boolean,
    val isScript: Boolean,
    val iconUrl: String?,
    val version: String,
    val versionCode: Int,
    val publishedAt: String,
    val releaseEpochMillis: Long,
    val stars: Int?,
    val starsRepository: String?,
    val detailPath: String,
) {
    val authorText: String
        get() = authors.joinToString(", ") { it.name }.ifBlank { "—" }

    fun matches(query: String): Boolean =
        id.contains(query, true) ||
            name.contains(query, true) ||
            summary.contains(query, true) ||
            authorText.contains(query, true) ||
            tags.any { it.contains(query, true) }
}

data class RepoRelease(
    val tag: String,
    val name: String,
    val version: String,
    val versionCode: Int,
    val prerelease: Boolean,
    val publishedAt: String,
    val changelog: String?,
    val zipUrl: String,
    val zipName: String,
    val zipSize: Long,
    val sha256: String,
    val releaseUrl: String,
    val immutable: Boolean,
)

data class RepoModuleDetail(
    val module: RepoModule,
    val license: String?,
    val homepage: String?,
    val support: String?,
    val sourceName: String?,
    val sourceUrl: String?,
    val sourceCommit: String?,
    val webUrl: String,
    val releases: List<RepoRelease>,
    val fromCache: Boolean = false,
) {
    val stableRelease: RepoRelease?
        get() = releases.firstOrNull { !it.prerelease } ?: releases.firstOrNull()
}

data class RepoCatalog(
    val modules: List<RepoModule>,
    val buildId: String,
    val stale: Boolean = false,
    val error: Throwable? = null,
)

open class RegistryFormatException(
    message: String,
) : Exception(message)

class UnsupportedSchemaException(
    val schemaVersion: Int,
) : RegistryFormatException("Unsupported registry schema version: $schemaVersion")

class RegistryIntegrityException(
    message: String,
) : Exception(message)

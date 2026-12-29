package com.kineticafeel.shortdrama.data

import android.content.Context
import org.json.JSONObject
import java.util.Locale

/**
 * Local drama copy overrides keyed by backend drama id.
 *
 * Backend translations take priority. Packaged translations remain available when the backend
 * falls back to another language, or when displaying old playback records without locale metadata.
 */
class DramaTextCatalog private constructor(private val context: Context) {
    private val lock = Any()
    private var assetTagsLoaded = false
    private var assetTags: Map<String, String> = emptyMap()
    private val catalogs = mutableMapOf<String, DramaTextData?>()

    fun localize(drama: Drama, languageTag: String?): Drama {
        if (hasRequestedDramaTranslation(drama.locale, languageTag)) return drama
        val entry = findEntry(languageTag, drama.id) ?: return drama
        return drama.copy(
            title = entry.title.ifBlank { drama.title },
            description = entry.description.ifBlank { drama.description },
        )
    }

    private fun findEntry(languageTag: String?, dramaId: String): DramaTextEntry? {
        val assetTag = resolveAssetTag(languageTag) ?: return null
        val catalog = loadCatalog(assetTag)
        return catalog?.entries?.get(dramaId)
    }

    private fun resolveAssetTag(languageTag: String?): String? {
        val contentTag = com.kineticafeel.shortdrama.i18n.AppLanguage.entries
            .firstOrNull { it.tag.equals(languageTag, ignoreCase = true) }?.contentTag ?: languageTag
        val requested = contentTag.normalizedLanguageTag()
        if (requested.isBlank()) return null
        val tags = availableAssetTags()
        tags[requested]?.let { return it }

        val primary = requested.primaryLanguage()
        if (primary.isBlank()) return null
        val primaryMatches = tags.filterKeys { it.primaryLanguage() == primary }.values
        return primaryMatches.singleOrNull()
    }

    private fun availableAssetTags(): Map<String, String> {
        if (assetTagsLoaded) return assetTags
        return synchronized(lock) {
            if (!assetTagsLoaded) {
                assetTags = context.assets.list(CatalogAssetDir).orEmpty()
                    .asSequence()
                    .filter { it.endsWith(CatalogFileExtension) }
                    .map { it.removeSuffix(CatalogFileExtension) }
                    .filter { it.isNotBlank() }
                    .associateBy { it.normalizedLanguageTag() }
                assetTagsLoaded = true
            }
            assetTags
        }
    }

    private fun loadCatalog(assetTag: String): DramaTextData? {
        val normalized = assetTag.normalizedLanguageTag()
        if (catalogs.containsKey(normalized)) return catalogs[normalized]
        return synchronized(lock) {
            if (!catalogs.containsKey(normalized)) {
                val data = runCatching {
                    context.assets.open("$CatalogAssetDir/$assetTag$CatalogFileExtension")
                        .bufferedReader()
                        .use { reader ->
                            parseCatalog(reader.readText())
                        }
                }.getOrNull()
                catalogs[normalized] = data
            }
            catalogs[normalized]
        }
    }

    private fun parseCatalog(raw: String): DramaTextData {
        val json = JSONObject(raw)
        val dramasJson = json.optJSONObject("dramas") ?: JSONObject()
        val entries = buildMap {
            val keys = dramasJson.keys()
            while (keys.hasNext()) {
                val dramaId = keys.next()
                val item = dramasJson.optJSONObject(dramaId) ?: continue
                val title = item.optString("title").trim()
                val description = item.optString("description").trim()
                if (dramaId.isNotBlank() && (title.isNotBlank() || description.isNotBlank())) {
                    put(dramaId, DramaTextEntry(title = title, description = description))
                }
            }
        }
        return DramaTextData(entries)
    }

    private data class DramaTextData(val entries: Map<String, DramaTextEntry>)

    private data class DramaTextEntry(
        val title: String,
        val description: String,
    )

    companion object {
        private const val CatalogAssetDir = "drama_text"
        private const val CatalogFileExtension = ".json"

        @Volatile
        private var instance: DramaTextCatalog? = null

        fun get(context: Context): DramaTextCatalog =
            instance ?: synchronized(this) {
                instance ?: DramaTextCatalog(context.applicationContext).also { instance = it }
            }
    }
}

internal fun hasRequestedDramaTranslation(backendLocale: String?, requestedLocale: String?): Boolean {
    val backend = backendLocale.normalizedLanguageTag()
    val requested = requestedLocale.normalizedLanguageTag()
    if (backend.isBlank() || requested.isBlank()) return false
    // Do not treat simplified and traditional Chinese as interchangeable translations.
    return backend == requested ||
        (backend.primaryLanguage() != "zh" && backend.primaryLanguage() == requested.primaryLanguage())
}

private fun String?.normalizedLanguageTag(): String =
    orEmpty().trim().replace('_', '-').lowercase(Locale.US)

private fun String.primaryLanguage(): String =
    substringBefore('-')

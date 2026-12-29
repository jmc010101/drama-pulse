package com.kineticafeel.shortdrama.data

import java.io.File
import java.io.FileOutputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** A response snapshot, before local title/description overrides are applied. */
internal data class DramaSnapshot(
    val dramas: List<Drama>,
    val effectiveLocale: String,
    val episodes: List<Episode> = emptyList(),
    val nextCursor: String? = null,
    val seed: String? = null,
    val total: Int = dramas.size,
)

/** Best-effort, versioned disk cache. All file I/O runs off the main thread. */
internal class DramaDiskCache(
    private val directory: File,
    private val now: () -> Long = System::currentTimeMillis,
    private val maxAgeMillis: Long = 7 * 24 * 60 * 60 * 1000L,
    private val maxBytes: Long = 100 * 1024 * 1024L,
    private val maxEntries: Int = 1_000,
    private val maxEntryBytes: Int = 2 * 1024 * 1024,
) {
    // Repository recreation must not race an older instance's write/prune/read cleanup.
    private val lock = sharedLock

    suspend fun read(key: String): DramaSnapshot? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            var file: File? = null
            try {
                file = fileFor(key)
                if (!file.isFile) return@synchronized null
                val limit = minOf(maxBytes, maxEntryBytes.toLong()).coerceAtLeast(0).toInt()
                require(file.length() <= limit)
                val text = file.readBoundedText(limit)
                text.checkJsonDepth()
                val json = JSONObject(text)
                require(json.getInt("version") == VERSION && json.getString("key") == key)
                require(now() - json.getLong("savedAt") in 0..maxAgeMillis)
                json.getJSONObject("snapshot").toSnapshot()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                file?.deleteSafely()
                null
            }
        }
    }

    suspend fun write(key: String, snapshot: DramaSnapshot) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            var temporary: File? = null
            try {
                val file = fileFor(key)
                val limit = minOf(maxBytes, maxEntryBytes.toLong()).coerceAtLeast(0)
                // Reject oversized models before building a second in-memory JSON object tree.
                if (key.length.toLong() + snapshot.estimatedSize() > limit) return@synchronized
                val savedAt = now()
                val bytes = JSONObject().put("version", VERSION).put("key", key).put("savedAt", savedAt)
                    .put("snapshot", snapshot.toJson()).toString().toByteArray(Charsets.UTF_8)
                if (bytes.size > limit) return@synchronized
                check(directory.isDirectory || directory.mkdirs())
                temporary = File.createTempFile(file.name, ".tmp", directory)
                FileOutputStream(temporary).use { it.write(bytes); it.fd.sync() }
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                file.setLastModified(savedAt)
                prune(savedAt)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A cache write must never turn a successful network response into a page error.
            } finally {
                temporary?.deleteSafely()
            }
        }
    }

    suspend fun remove(key: String) = withContext(Dispatchers.IO) {
        synchronized(lock) { try { fileFor(key).deleteSafely() } catch (_: Exception) { }; Unit }
    }

    private fun fileFor(key: String) = File(directory, "${cacheHash(key)}.json")

    private fun prune(time: Long) {
        val allFiles = directory.listFiles().orEmpty()
        // Leave active writers alone, but eventually remove leftovers from terminated processes.
        allFiles.filter { it.extension == "tmp" && time - it.lastModified() > maxAgeMillis }
            .forEach { it.deleteSafely() }
        val files = allFiles.filter { it.extension == "json" }.sortedByDescending { it.lastModified() }
        var bytes = 0L
        var entries = 0
        for (file in files) {
            if (time - file.lastModified() !in 0..maxAgeMillis || entries >= maxEntries || bytes + file.length() > maxBytes) {
                file.deleteSafely()
            } else {
                bytes += file.length()
                entries++
            }
        }
    }

    companion object {
        private const val VERSION = 1
        private val sharedLock = Any()
    }
}

private fun File.deleteSafely() {
    try { delete() } catch (_: Exception) { /* Cleanup is also best-effort. */ }
}

private fun File.readBoundedText(limit: Int): String = inputStream().use { input ->
    val output = ByteArrayOutputStream(minOf(limit, 8192))
    val buffer = ByteArray(8192)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        require(output.size().toLong() + count <= limit) // Also covers growth after the length check.
        output.write(buffer, 0, count)
    }
    output.toString(Charsets.UTF_8.name())
}

/** org.json parses recursively; corrupt nested input must not exhaust the thread stack. */
private fun String.checkJsonDepth() {
    var depth = 0
    var quoted = false
    var escaped = false
    for (character in this) {
        if (quoted) {
            if (escaped) escaped = false
            else if (character == '\\') escaped = true
            else if (character == '"') quoted = false
        } else when (character) {
            '"' -> quoted = true
            '{', '[' -> { depth++; require(depth <= 32) }
            '}', ']' -> { depth--; require(depth >= 0) }
        }
    }
}

/** Allocation preflight; the encoded byte length is checked separately before writing. */
private fun DramaSnapshot.estimatedSize(): Long {
    fun String?.size() = this?.length?.toLong() ?: 0L
    fun Map<String, CaptionTrack>.sizeEstimate() = entries.sumOf { (tag, track) ->
        32L + tag.length + track.url.length + track.format.length
    }
    return 128L + effectiveLocale.length + nextCursor.size() + seed.size() + dramas.sumOf { drama ->
        256L + drama.id.length + drama.title.length + drama.cover.length + drama.description.length +
            drama.firstEpisodeUrl.size() + drama.firstEpisodeCaptions.sizeEstimate() + drama.tag.length +
            drama.favorites.length + drama.likes.length + drama.views.length + drama.locale.size() +
            drama.genres.sumOf { it.length.toLong() + 3 }
    } + episodes.sumOf { episode ->
        128L + episode.dramaId.length + episode.videoUrl.length + episode.captions.sizeEstimate() +
            episode.rewardFractions.size.toLong() * 16
    }
}

internal fun cacheHash(value: String): String = MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

private fun DramaSnapshot.toJson(): JSONObject = JSONObject()
    .put("locale", effectiveLocale).put("dramas", JSONArray(dramas.map { it.toJson() }))
    .put("episodes", JSONArray(episodes.map { it.toJson() }))
    .put("nextCursor", nextCursor ?: JSONObject.NULL).put("seed", seed ?: JSONObject.NULL).put("total", total)

private fun JSONObject.toSnapshot() = DramaSnapshot(
    dramas = getJSONArray("dramas").objects().map { it.toDrama() },
    effectiveLocale = getString("locale"),
    episodes = getJSONArray("episodes").objects().map { it.toEpisode() },
    nextCursor = nullableString("nextCursor"), seed = nullableString("seed"), total = getInt("total"),
).also { snapshot ->
    // Duplicate IDs would become duplicate keys in the home/search LazyGrid.
    require(snapshot.dramas.all { it.id.isNotBlank() })
    require(snapshot.dramas.map { it.id }.toSet().size == snapshot.dramas.size)
}

private fun Drama.toJson(): JSONObject = JSONObject()
    .put("id", id).put("title", title).put("episodes", episodes).put("cover", cover).put("description", description)
    .put("type", type?.wire ?: JSONObject.NULL).put("copyright", copyright?.wire ?: JSONObject.NULL)
    .put("firstEpisodeUrl", firstEpisodeUrl ?: JSONObject.NULL).put("firstEpisodeCaptions", firstEpisodeCaptions.toJson())
    .put("tag", tag).put("favorites", favorites).put("likes", likes).put("views", views)
    .put("genres", JSONArray(genres)).put("locale", locale ?: JSONObject.NULL)
    .put("favoriteCount", favoriteCount ?: JSONObject.NULL).put("isFavorited", isFavorited ?: JSONObject.NULL)
    .put("typeCode", typeCode ?: JSONObject.NULL).put("firstEpisode", firstEpisode?.toJson() ?: JSONObject.NULL)

private fun JSONObject.toDrama() = Drama(
    id = getString("id"), title = getString("title"), episodes = getInt("episodes"), cover = getString("cover"),
    description = getString("description"), type = DramaType.fromWire(nullableString("type")),
    copyright = DramaCopyright.fromWire(nullableString("copyright")), firstEpisodeUrl = nullableString("firstEpisodeUrl"),
    firstEpisodeCaptions = getJSONObject("firstEpisodeCaptions").toCaptions(), tag = getString("tag"),
    favorites = getString("favorites"), likes = getString("likes"), views = getString("views"),
    genres = getJSONArray("genres").let { array -> (0 until array.length()).map(array::getString) },
    locale = nullableString("locale"),
    favoriteCount = nullableLong("favoriteCount"), isFavorited = nullableBoolean("isFavorited"),
    typeCode = nullableString("typeCode") ?: nullableString("type"),
    firstEpisode = optJSONObject("firstEpisode")?.toEpisode(),
)

private fun Episode.toJson(): JSONObject = JSONObject().put("dramaId", dramaId).put("index", index)
    .put("videoUrl", videoUrl).put("captions", captions.toJson()).put("rewardFractions", JSONArray(rewardFractions))
    .put("id", id ?: JSONObject.NULL).put("likeCount", likeCount ?: JSONObject.NULL)
    .put("isLiked", isLiked ?: JSONObject.NULL).put("playCount", playCount ?: JSONObject.NULL)

private fun JSONObject.toEpisode() = Episode(
    dramaId = getString("dramaId"), index = getInt("index"), videoUrl = getString("videoUrl"),
    captions = getJSONObject("captions").toCaptions(),
    id = nullableString("id"), likeCount = nullableLong("likeCount"),
    isLiked = nullableBoolean("isLiked"), playCount = nullableLong("playCount"),
    rewardFractions = getJSONArray("rewardFractions").let { array -> (0 until array.length()).map { array.getDouble(it).toFloat() } },
)

private fun Map<String, CaptionTrack>.toJson(): JSONObject = JSONObject().also { json ->
    forEach { (tag, track) -> json.put(tag, JSONObject().put("url", track.url).put("format", track.format)) }
}

private fun JSONObject.toCaptions(): Map<String, CaptionTrack> = keys().asSequence().associateWith { tag ->
    getJSONObject(tag).let { CaptionTrack(it.getString("url"), it.getString("format")) }
}

private fun JSONObject.nullableString(key: String): String? = if (!has(key) || isNull(key)) null else getString(key)
private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map(::getJSONObject)

private fun JSONObject.nullableLong(key: String): Long? = if (!has(key) || isNull(key)) null else getLong(key)
private fun JSONObject.nullableBoolean(key: String): Boolean? = if (!has(key) || isNull(key)) null else getBoolean(key)

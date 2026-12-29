package com.kineticafeel.shortdrama.data

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DramaDiskCacheTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun snapshot() = DramaSnapshot(
        dramas = listOf(Drama("id", "标题", 42, "https://example.com/cover.png", "description",
            type = DramaType.LIVE, copyright = DramaCopyright.OWNED,
            firstEpisodeUrl = "https://example.com/first.mp4",
            firstEpisodeCaptions = mapOf("ms-MY" to CaptionTrack("https://example.com/ms.srt", "srt")),
            tag = "hot", favorites = "123", likes = "234", views = "345", genres = listOf("drama"), locale = "en-US")),
        effectiveLocale = "en-US",
        episodes = listOf(Episode("id", 1, "https://example.com/first.mp4",
            mapOf("ms-MY" to CaptionTrack("https://example.com/ms.srt", "srt")), listOf(0.5f, 0.9f))),
        nextCursor = "opaque-cursor", seed = "seed", total = 42,
    )

    @Test fun completeSnapshotSurvivesAStoreRestart() = runBlocking {
        val dir = temporary.newFolder()
        DramaDiskCache(dir).write("query", snapshot())
        assertEquals(snapshot(), DramaDiskCache(dir).read("query"))
        assertNull(DramaDiskCache(dir).read("different-query"))
    }

    @Test fun v1SnapshotWithoutNewFieldsStillRestoresPlaybackAndCaptions() = runBlocking {
        val dir = temporary.newFolder()
        val cache = DramaDiskCache(dir)
        cache.write("legacy", snapshot())
        val file = dir.listFiles()!!.single()
        val json = JSONObject(file.readText())
        val stored = json.getJSONObject("snapshot")
        val drama = stored.getJSONArray("dramas").getJSONObject(0)
        listOf("favoriteCount", "isFavorited", "firstEpisode", "typeCode").forEach(drama::remove)
        drama.put("favorites", "5.5M").put("likes", "5.5k")
        val episode = stored.getJSONArray("episodes").getJSONObject(0)
        listOf("id", "likeCount", "isLiked", "playCount").forEach(episode::remove)
        file.writeText(json.toString())
        val restored = cache.read("legacy")!!
        assertEquals(snapshot().episodes, restored.episodes)
        assertNull(restored.dramas.single().favoriteCount)
        assertNull(restored.episodes.single().id)
        assertEquals("https://example.com/first.mp4", restored.episodes.single().videoUrl)
        assertEquals("https://example.com/ms.srt", restored.episodes.single().captions["ms-MY"]!!.url)
    }

    @Test fun v2NumericCountsIdentityAndSelectionsSurviveDiskRoundTrip() = runBlocking {
        val dir = temporary.newFolder()
        val episode = snapshot().episodes.single().copy(id = "uuid", likeCount = 5432, isLiked = true, playCount = 321)
        val drama = snapshot().dramas.single().copy(favoriteCount = 123, isFavorited = true,
            firstEpisode = episode, typeCode = "custom-category")
        val expected = snapshot().copy(dramas = listOf(drama), episodes = listOf(episode))
        DramaDiskCache(dir).write("v2", expected)
        assertEquals(expected, DramaDiskCache(dir).read("v2"))
    }

    @Test fun expiredOrFutureDatedSnapshotsAreCacheMisses() = runBlocking {
        var now = 1_000L
        val dir = temporary.newFolder()
        val cache = DramaDiskCache(dir, now = { now }, maxAgeMillis = 100)
        cache.write("query", snapshot())
        now = 1_101L
        assertNull(cache.read("query"))
        assertTrue(dir.listFiles().orEmpty().isEmpty())
        cache.write("query", snapshot())
        now = 1_000L
        assertNull(cache.read("query"))
    }

    @Test fun corruptAndOldSchemaFilesAreRemovedWithoutThrowing() = runBlocking {
        val dir = temporary.newFolder()
        val cache = DramaDiskCache(dir)
        cache.write("query", snapshot())
        val file = dir.listFiles()!!.single()
        file.writeText("incomplete json")
        assertNull(cache.read("query")); assertFalse(file.exists())
        cache.write("query", snapshot())
        val data = JSONObject(file.readText()).put("version", 999)
        file.writeText(data.toString())
        assertNull(cache.read("query")); assertFalse(file.exists())
    }

    @Test fun interruptedTemporaryWriteDoesNotReplaceLastCompleteSnapshot() = runBlocking {
        val dir = temporary.newFolder()
        val cache = DramaDiskCache(dir)
        cache.write("query", snapshot())
        val interrupted = File(dir, dir.listFiles()!!.single().name + ".tmp").apply { writeText("partial") }
        assertEquals(snapshot(), DramaDiskCache(dir).read("query"))
        cache.write("query", snapshot().copy(total = 99))
        assertEquals(99, cache.read("query")!!.total)
        // A new writer must not share or delete another writer's temporary file.
        assertEquals(listOf(interrupted), dir.listFiles()!!.filter { it.extension == "tmp" })
    }

    @Test fun pruningKeepsNewestEntriesWithinCountAndByteLimits() = runBlocking {
        var now = 1_000L
        val dir = temporary.newFolder()
        val cache = DramaDiskCache(dir, now = { now }, maxEntries = 2)
        for (key in listOf("a", "b", "c")) { cache.write(key, snapshot()); now++ }
        assertNull(cache.read("a")); assertNotNull(cache.read("b")); assertNotNull(cache.read("c"))
        val entryBytes = dir.listFiles()!!.maxOf { it.length() }
        val bounded = DramaDiskCache(dir, now = { now }, maxBytes = entryBytes * 2 - 1)
        bounded.write("d", snapshot())
        assertTrue(dir.listFiles()!!.sumOf { it.length() } < entryBytes * 2)
        assertNotNull(bounded.read("d"))
    }

    @Test fun unavailableDiskIsBestEffortAndOversizedSnapshotsAreNotWritten() = runBlocking {
        val notDirectory = temporary.newFile()
        val cache = DramaDiskCache(notDirectory)
        cache.write("query", snapshot())
        assertNull(cache.read("query"))
        val dir = temporary.newFolder()
        val bounded = DramaDiskCache(dir, maxBytes = 10)
        bounded.write("query", snapshot())
        assertNull(bounded.read("query"))
    }

    @Test fun entryLimitIsIndependentOfTotalCapacityAndPreservesPreviousSnapshot() = runBlocking {
        val dir = temporary.newFolder()
        val cache = DramaDiskCache(dir, maxBytes = 100_000, maxEntryBytes = 4_096)
        cache.write("query", snapshot())
        val huge = snapshot().copy(dramas = listOf(snapshot().dramas.single().copy(description = "x".repeat(8_192))))
        cache.write("query", huge)
        assertEquals(snapshot(), cache.read("query"))
        val encodedTooLarge = snapshot().copy(dramas = listOf(snapshot().dramas.single().copy(description = "中".repeat(2_000))))
        cache.write("query", encodedTooLarge)
        assertEquals(snapshot(), cache.read("query"))
        val file = dir.listFiles()!!.single()
        file.writeText("x".repeat(4_097))
        assertNull(cache.read("query"))
        assertFalse(file.exists())
    }

    @Test fun deeplyNestedCorruptionAndDuplicateIdsAreCacheMisses() = runBlocking {
        val dir = temporary.newFolder()
        val cache = DramaDiskCache(dir)
        cache.write("query", snapshot())
        val file = dir.listFiles()!!.single()
        file.writeText("[".repeat(10_000) + "0" + "]".repeat(10_000))
        assertNull(cache.read("query"))
        cache.write("query", snapshot().copy(dramas = snapshot().dramas + snapshot().dramas))
        assertNull(cache.read("query"))
        val escaped = snapshot().copy(dramas = listOf(snapshot().dramas.single().copy(description = "\"\\" + "[".repeat(100))))
        cache.write("query", escaped)
        assertEquals(escaped, cache.read("query"))
    }

    @Test fun concurrentInstancesNeverShareTemporaryFilesOrExposePartialJson() = runBlocking {
        val dir = temporary.newFolder()
        val stores = List(4) { DramaDiskCache(dir) }
        stores.mapIndexed { index, cache -> async {
            repeat(10) { iteration ->
                cache.write("query", snapshot().copy(total = index * 10 + iteration))
                val restored = cache.read("query")
                assertNotNull(restored)
                assertEquals(snapshot().dramas, restored!!.dramas)
            }
        } }.awaitAll()
        assertNotNull(DramaDiskCache(dir).read("query"))
        assertFalse(dir.listFiles()!!.any { it.extension == "tmp" })
    }

    @Test fun cancellationIsNotTreatedAsCacheCorruption() = runBlocking {
        val dir = temporary.newFolder()
        DramaDiskCache(dir).write("query", snapshot())
        val cancelled = DramaDiskCache(dir, now = { throw CancellationException("cancelled") })
        try { cancelled.read("query"); fail("Expected cancellation") } catch (_: CancellationException) { }
        try { cancelled.write("query", snapshot()); fail("Expected cancellation") } catch (_: CancellationException) { }
        assertEquals(snapshot(), DramaDiskCache(dir).read("query"))
    }

    @Test fun failedSerializationPreservesPreviousSnapshotAndExpiredTemporaryFilesArePruned() = runBlocking {
        val dir = temporary.newFolder()
        val cache = DramaDiskCache(dir, now = { 1_000L }, maxAgeMillis = 100)
        cache.write("query", snapshot())
        val invalid = snapshot().copy(episodes = listOf(snapshot().episodes.single().copy(rewardFractions = listOf(Float.NaN))))
        cache.write("query", invalid)
        assertEquals(snapshot(), cache.read("query"))
        val orphan = File(dir, "orphan.tmp").apply { writeText("partial"); setLastModified(1L) }
        cache.write("query", snapshot())
        assertFalse(orphan.exists())
    }
}

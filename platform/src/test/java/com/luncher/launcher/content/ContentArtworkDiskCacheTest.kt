package com.luncher.launcher.content

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ContentArtworkDiskCacheTest {
    @get:Rule val temporary = TemporaryFolder()

    private val root: File get() = File(temporary.root, "artwork")
    private fun newCache(limit: Long = 64L * 1024 * 1024) = ContentArtworkDiskCache({ root }, limit)

    @Test
    fun `construction does not resolve or create the cache directory`() {
        ContentArtworkDiskCache(directory = { error("Construction must not touch storage") })
        assertFalse(root.exists())
    }

    @Test
    fun `a bounded cache evicts the least recently used source and collects abandoned writes`() {
        val cache = newCache(12)
        val first = byteArrayOf(1, 1, 1, 1)
        val second = byteArrayOf(2, 2, 2, 2)
        val third = byteArrayOf(3, 3, 3, 3)
        cache.keep("first", first) { false }
        val firstFile = root.listFiles()!!.single()
        assertTrue(firstFile.setLastModified(1_000))
        cache.keep("second", second) { false }
        val secondFile = root.listFiles()!!.single { it != firstFile }
        assertTrue(secondFile.setLastModified(2_000))
        cache.keep("first", null) { false }
        File(root, "abandoned.tmp").writeBytes(ByteArray(20))
        cache.keep("third", third) { false }
        cache.keep("fourth", third) { false }
        assertNull(cache.read("second") { false })
        assertArrayEquals(first, cache.read("first") { false })
        assertArrayEquals(third, cache.read("third") { false })
        assertArrayEquals(third, cache.read("fourth") { false })
        assertEquals(12L, root.listFiles()!!.sumOf { it.length() })
        assertTrue(root.listFiles()!!.all { it.name.matches(Regex("[0-9a-f]{64}")) })
    }

    @Test
    fun `oversized sources cannot be written and oversized stored entries are not read`() {
        val cache = newCache()
        cache.keep("oversized", ByteArray(ContentArtworkDiskCache.MAX_ENTRY_BYTES + 1)) { false }
        assertFalse(root.exists())
        cache.keep("poster", byteArrayOf(1)) { false }
        val stored = root.listFiles()!!.single()
        RandomAccessFile(stored, "rw").use { it.setLength(ContentArtworkDiskCache.MAX_ENTRY_BYTES + 1L) }
        assertNull(cache.read("poster") { false })
        cache.retain(setOf("poster")) { false }
        assertTrue(root.listFiles()!!.isEmpty())
    }

    @Test
    fun `a source larger than the disk budget is not stored`() {
        val cache = newCache(4)
        cache.keep("poster", ByteArray(5)) { false }
        assertFalse(root.exists())
    }

    @Test
    fun `stopping a partial replacement removes its temporary file and keeps the previous complete source`() {
        val cache = newCache()
        val original = byteArrayOf(1, 2, 3)
        cache.keep("poster", original) { false }
        var stoppedDuringWrite = false
        cache.keep("poster", ByteArray(20_000)) {
            root.listFiles()!!.any { it.name.endsWith(".tmp") && it.length() > 0 }.also {
                if (it) stoppedDuringWrite = true
            }
        }
        assertTrue(stoppedDuringWrite)
        assertArrayEquals(original, cache.read("poster") { false })
        assertEquals(1, root.listFiles()!!.size)
    }

    @Test
    fun `retention copies its set removes all unretained sources and blocks an older load from restoring one`() {
        val cache = newCache()
        val bytes = byteArrayOf(1, 2, 3)
        cache.keep("kept", bytes) { false }
        cache.keep("removed", bytes) { false }
        File(root, "leftover.tmp").writeBytes(bytes)
        val retained = mutableSetOf("kept")
        cache.retain(retained) { false }
        retained.clear()
        cache.keep("removed", bytes) { false }
        assertNull(cache.read("removed") { false })
        cache.keep("kept", bytes) { false }
        assertArrayEquals(bytes, cache.read("kept") { false })
        assertEquals(1, root.listFiles()!!.size)
        cache.retain(emptySet()) { false }
        assertTrue(root.listFiles()!!.isEmpty())
        cache.retain(setOf("removed")) { false }
        cache.keep("removed", bytes) { false }
        assertArrayEquals(bytes, cache.read("removed") { false })
    }

    @Test
    fun `stopped reads writes and retention leave the stored source alone`() {
        val cache = newCache()
        val bytes = byteArrayOf(1, 2, 3)
        cache.keep("poster", bytes) { false }
        assertNull(cache.read("poster") { true })
        cache.keep("poster", byteArrayOf(4, 5, 6)) { true }
        cache.retain(emptySet()) { true }
        assertArrayEquals(bytes, cache.read("poster") { false })
    }

    @Test
    fun `concurrent replacements never expose partial bytes to another instance`() {
        val cache = newCache()
        val first = ByteArray(30_000) { 1 }
        val second = ByteArray(40_000) { 2 }
        cache.keep("poster", first) { false }
        val another = newCache()
        val workers = Executors.newFixedThreadPool(3)
        try {
            val tasks = listOf(
                workers.submit { repeat(20) { cache.keep("poster", first) { false } } },
                workers.submit { repeat(20) { another.keep("poster", second) { false } } },
                workers.submit {
                    repeat(100) {
                        val bytes = another.read("poster") { false }
                        assertTrue(bytes == null || bytes.contentEquals(first) || bytes.contentEquals(second))
                    }
                },
            )
            for (task in tasks) task.get(5, TimeUnit.SECONDS)
        } finally {
            workers.shutdownNow()
            assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS))
        }
        assertEquals(1, root.listFiles()!!.size)
        val bytes = cache.read("poster") { false }!!
        assertTrue(bytes.contentEquals(first) || bytes.contentEquals(second))
    }
}

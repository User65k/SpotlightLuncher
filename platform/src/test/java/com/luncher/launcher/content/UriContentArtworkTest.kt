package com.luncher.launcher.content

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import com.luncher.domain.content.ChannelId
import com.luncher.domain.content.ContentCatalog
import com.luncher.domain.content.ContentChannel
import com.luncher.domain.content.ContentPreferences
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.content.WatchNextType
import com.luncher.domain.content.contentArtworkUris
import com.luncher.domain.content.dismissal
import com.luncher.launcher.outside.OutsideCalls
import com.luncher.launcher.outside.AnotherApp
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UriContentArtworkTest {

    private val context = RuntimeEnvironment.getApplication()
    private val calls = OutsideCalls()
    private val adapter = UriContentArtwork(context, calls)

    private fun png(width: Int = 400, height: Int = 200): ByteArray {
        val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.RED)
        return try {
            ByteArrayOutputStream().use { output ->
                assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, output))
                output.toByteArray()
            }
        } finally { image.recycle() }
    }

    @Test
    fun `loads one local image at display size and serves a cache hit on main without reopening`() {
        val provider = AnotherApp.install()
        val uri = provider.sends("poster", png()).toString()
        val image = contentJob { adapter.load(uri, 80, 40) { false } }
        assertNotNull(image)
        assertEquals(80, image!!.width)
        assertEquals(40, image.height)
        assertEquals(Color.RED, image.getPixel(40, 20))
        assertEquals(1, provider.opens)
        assertSame(image, adapter.load(uri, 80, 40) { false })
        assertEquals(1, provider.opens)
        val otherSize = contentJob { adapter.load(uri, 40, 20) { false } }
        assertEquals(40, otherSize!!.width)
        assertEquals(1, provider.opens)
    }

    @Test
    fun `encoded sources survive adapter recreation and are shared across output dimensions`() {
        val provider = AnotherApp.install()
        val bytes = png()
        val uri = provider.sends("poster", bytes).toString()
        assertNotNull(contentJob { adapter.load(uri, 40, 20) { false } })
        val stored = File(context.cacheDir, "content-artwork").listFiles()!!.single()
        assertTrue(stored.name.matches(Regex("[0-9a-f]{64}")))
        assertArrayEquals(bytes, stored.readBytes())
        val restarted = UriContentArtwork(context, OutsideCalls())
        assertNull(restarted.load(uri, 200, 100) { false })
        val image = contentJob { restarted.load(uri, 200, 100) { false } }!!
        assertEquals(200, image.width)
        assertEquals(100, image.height)
        assertEquals(Color.RED, image.getPixel(100, 50))
        assertEquals(1, provider.opens)
        assertEquals(1, stored.parentFile!!.listFiles()!!.size)
    }

    @Test
    fun `remote cache keys hide URL paths credentials in queries and size variants`() {
        val uri = "https://example.test/private/path/poster.png?token=private-value"
        var connections = 0
        val bytes = png()
        val first = UriContentArtwork(context, calls, { url -> connections++; Response(url, bytes = bytes) }, 5_000)
        assertNotNull(contentJob { first.load(uri, 80, 40) { false } })
        val restarted = UriContentArtwork(context, calls, { error("Cached artwork must not reconnect") }, 5_000)
        assertNotNull(contentJob { restarted.load(uri, 160, 90) { false } })
        assertEquals(1, connections)
        val files = File(context.cacheDir, "content-artwork").listFiles()!!
        assertEquals(1, files.size)
        assertTrue(files.single().name.matches(Regex("[0-9a-f]{64}")))
        assertArrayEquals(bytes, files.single().readBytes())
    }

    @Test
    fun `corrupt truncated undecodable and oversized disk entries fall back to the original and are repaired`() {
        val provider = AnotherApp.install()
        val bytes = png()
        val uri = provider.sends("poster", bytes).toString()
        assertNotNull(contentJob { adapter.load(uri, 80, 40) { false } })
        val stored = File(context.cacheDir, "content-artwork").listFiles()!!.single()
        var expectedOpens = 1
        for (bad in listOf(bytes.copyOf(bytes.size / 2), bytes.copyOf().apply { this[29] = (this[29].toInt() xor 1).toByte() },
            "not an image".toByteArray(), ByteArray(4 * 1024 * 1024 + 1))) {
            stored.writeBytes(bad)
            val restarted = UriContentArtwork(context, calls)
            val image = contentJob { restarted.load(uri, 80, 40) { false } }!!
            assertEquals(Color.RED, image.getPixel(40, 20))
            assertEquals(++expectedOpens, provider.opens)
            assertArrayEquals(bytes, stored.readBytes())
        }
    }

    @Test
    fun `unavailable disk cache does not discard successfully fetched artwork or its memory cache`() {
        val root = File(context.cacheDir, "content-artwork")
        root.writeText("A file blocks the cache directory")
        val provider = AnotherApp.install()
        val uri = provider.sends("poster", png()).toString()
        val image = contentJob { adapter.load(uri, 80, 40) { false } }!!
        assertEquals(Color.RED, image.getPixel(40, 20))
        assertSame(image, adapter.load(uri, 80, 40) { false })
        assertNotNull(contentJob { UriContentArtwork(context, calls).load(uri, 80, 40) { false } })
        assertEquals(2, provider.opens)
        assertTrue(root.isFile)
    }

    @Test
    fun `construction main misses and main retention never touch cacheDir even with a disk hit`() {
        val guarded = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getCacheDir(): File {
                assertFalse("cacheDir accessed on main", Looper.myLooper() == Looper.getMainLooper())
                return super.getCacheDir()
            }
        }
        val provider = AnotherApp.install()
        val uri = provider.sends("poster", png()).toString()
        val first = UriContentArtwork(guarded, calls)
        assertNull(first.load(uri, 80, 40) { false })
        first.retain(emptySet()) { false }
        assertNotNull(contentJob { first.load(uri, 80, 40) { false } })
        val restarted = UriContentArtwork(guarded, calls)
        assertNull(restarted.load(uri, 80, 40) { false })
        restarted.retain(emptySet()) { false }
        assertNotNull(contentJob { restarted.load(uri, 80, 40) { false } })
        assertEquals(1, provider.opens)
    }

    @Test
    fun `catalog pruning removes off and dismissed programs while another eligible channel retains shared artwork`() {
        val provider = AnotherApp.install()
        val shared = provider.sends("shared", png()).toString()
        val removed = provider.sends("removed", png()).toString()
        val watch = ContentProgram(1, "tv.movies", "Film", "movies://play", posterUri = shared, watchNextType = WatchNextType.CONTINUE)
        val preview = watch.copy(id = 2, watchNextType = null, thumbnailUri = removed)
        val other = preview.copy(id = 3, intentUri = "movies://other", thumbnailUri = null)
        val catalog = ContentCatalog(listOf(watch), listOf(ContentChannel(1, "tv.movies", "First", listOf(preview)),
            ContentChannel(2, "tv.movies", "Second", listOf(other))))
        val preferences = ContentPreferences(true, true)
        contentJob { adapter.retain(contentArtworkUris(catalog, preferences)) { false } }
        val sharedImage = contentJob { adapter.load(shared, 80, 40) { false } }!!
        val removedImage = contentJob { adapter.load(removed, 80, 40) { false } }!!
        assertNotNull(contentJob { adapter.load(removed, 160, 80) { false } })
        val changed = preferences.copy(channelOverrides = mapOf(ChannelId("tv.movies", 1) to false),
            dismissedPrograms = setOf(watch.dismissal()))
        contentJob { adapter.retain(contentArtworkUris(catalog, changed)) { false } }
        assertSame(sharedImage, adapter.load(shared, 80, 40) { false })
        assertNull(adapter.load(removed, 80, 40) { false })
        assertNull(adapter.load(removed, 160, 80) { false })
        assertFalse(removedImage.isRecycled)
        assertEquals(1, File(context.cacheDir, "content-artwork").listFiles()!!.size)
        assertNotNull(contentJob { UriContentArtwork(context, calls).load(shared, 160, 80) { false } })
        assertEquals(2, provider.opens)
        contentJob { adapter.retain(contentArtworkUris(catalog.copy(channels = emptyList()), changed)) { false } }
        assertNull(adapter.load(shared, 80, 40) { false })
        assertFalse(sharedImage.isRecycled)
        assertTrue(File(context.cacheDir, "content-artwork").listFiles()!!.isEmpty())
    }

    @Test
    fun `stopped retention leaves both caches available`() {
        val provider = AnotherApp.install()
        val uri = provider.sends("poster", png()).toString()
        val image = contentJob { adapter.load(uri, 80, 40) { false } }!!
        contentJob { adapter.retain(emptySet()) { true } }
        assertSame(image, adapter.load(uri, 80, 40) { false })
        assertNotNull(contentJob { UriContentArtwork(context, calls).load(uri, 160, 80) { false } })
        assertEquals(1, provider.opens)
    }

    @Test
    fun `landscape artwork stays tight within a portrait requested box`() {
        assertTightImage(400, 200, 80, 120, 80, 40)
        assertTightImage(400, 201, 80, 120, 80, 40)
    }

    @Test
    fun `landscape artwork stays tight within a square requested box`() {
        assertTightImage(400, 200, 80, 80, 80, 40)
    }

    @Test
    fun `portrait artwork stays tight within a landscape requested box`() {
        assertTightImage(200, 400, 120, 80, 40, 80)
    }

    @Test
    fun `tight artwork keeps at least one pixel on each side`() {
        assertTightImage(400, 1, 1, 80, 1, 1)
        assertTightImage(1, 400, 80, 1, 1, 1)
    }

    private fun assertTightImage(sourceWidth: Int, sourceHeight: Int, width: Int, height: Int, expectedWidth: Int, expectedHeight: Int) {
        val provider = AnotherApp.install()
        val uri = provider.sends("poster-$sourceWidth-$sourceHeight", png(sourceWidth, sourceHeight)).toString()
        val image = contentJob { adapter.load(uri, width, height) { false } }!!
        assertTrue(image.width in 1..width)
        assertTrue(image.height in 1..height)
        assertEquals(expectedWidth, image.width)
        assertEquals(expectedHeight, image.height)
        for (x in 0 until image.width) {
            assertEquals(Color.RED, image.getPixel(x, 0))
            assertEquals(Color.RED, image.getPixel(x, image.height - 1))
        }
        for (y in 0 until image.height) {
            assertEquals(Color.RED, image.getPixel(0, y))
            assertEquals(Color.RED, image.getPixel(image.width - 1, y))
        }
    }

    @Test
    fun `accepts Android resource streams without going to the network`() {
        val uri = android.net.Uri.parse("android.resource://com.example.artwork/42")
        org.robolectric.Shadows.shadowOf(context.contentResolver).registerInputStream(uri, ByteArrayInputStream(png()))
        assertNotNull(contentJob { adapter.load(uri.toString(), 80, 40) { false } })
    }

    @Test
    fun `cache miss on main cancelled load unsafe schemes and excessive output sizes do no IO`() {
        val provider = AnotherApp.install()
        val uri = provider.sends("poster", png()).toString()
        assertNull(adapter.load(uri, 80, 40) { false })
        assertNull(contentJob { adapter.load(uri, 80, 40) { true } })
        assertNull(contentJob { adapter.load(uri, 0, 40) { false } })
        assertNull(contentJob { adapter.load(uri, Int.MAX_VALUE, Int.MAX_VALUE) { false } })
        assertNull(contentJob { adapter.load(uri, 2_048, 2_048) { false } })
        for (scheme in listOf("file", "data", "javascript", "ftp", "intent")) {
            assertNull(contentJob { adapter.load("$scheme://example/private", 80, 40) { false } })
        }
        assertEquals(0, provider.opens)
    }

    @Test
    fun `refuses truncated corrupt oversized and high megapixel images`() {
        val provider = AnotherApp.install()
        val bytes = png()
        val bad = bytes.copyOf().apply { this[29] = (this[29].toInt() xor 1).toByte() }
        // IHDR gives a huge image while its CRC is repaired: no huge pixel allocation is needed.
        val huge = bytes.copyOf()
        huge[16] = 0; huge[17] = 0; huge[18] = 0x7f; huge[19] = 0xff.toByte()
        val crc = java.util.zip.CRC32().apply { update(huge, 12, 17) }.value
        for (index in 0..3) huge[29 + index] = (crc ushr (24 - index * 8)).toByte()
        for ((name, data) in listOf("short" to bytes.copyOf(bytes.size / 2), "bad" to bad, "large" to ByteArray(4 * 1024 * 1024 + 1), "huge" to huge, "undecodable" to "not an image".toByteArray())) {
            val uri = provider.sends(name, data).toString()
            assertNull(name, contentJob { adapter.load(uri, 80, 40) { false } })
        }
        assertTrue(File(context.cacheDir, "content-artwork").listFiles().isNullOrEmpty())
    }

    @Test
    fun `bounded memory cache evicts old images without recycling images still shown`() {
        val provider = AnotherApp.install()
        val bytes = png(400, 400)
        val uri = provider.sends("poster", bytes).toString()
        val first = contentJob { adapter.load(uri, 1_024, 1_024) { false } }!!
        assertEquals(4 * 1024 * 1024, first.allocationByteCount)
        assertNotNull(contentJob { adapter.load(provider.sends("second", bytes).toString(), 1_024, 1_024) { false } })
        assertNotNull(contentJob { adapter.load(provider.sends("third", bytes).toString(), 1_024, 1_024) { false } })
        assertFalse(first.isRecycled)
        assertNull(adapter.load(uri, 1_024, 1_024) { false })
    }

    @Test
    fun `network runs outside main with connection and read timeouts and closes its response`() {
        val connection = Response(URL("https://example.test/poster"), bytes = png())
        val network = UriContentArtwork(context, calls, {
            assertFalse(Looper.myLooper() == Looper.getMainLooper())
            assertTrue(Thread.currentThread().name.startsWith("luncher-outside-"))
            connection
        }, 5_000)
        assertNotNull(contentJob { network.load(connection.url.toString(), 80, 40) { false } })
        assertEquals(2_500, connection.connectTimeout)
        assertEquals(2_500, connection.readTimeout)
        assertFalse(connection.instanceFollowRedirects)
        assertFalse(connection.useCaches)
        assertTrue(connection.disconnected)
        assertTrue(connection.closed)
    }

    @Test
    fun `follows bounded relative redirects but not file targets credentials or TLS downgrades`() {
        val urls = mutableListOf<String>()
        var location = "/next"
        val network = UriContentArtwork(context, calls, { url ->
            urls += url.toString()
            if (url.path == "/poster") Response(url, 302, headers = mapOf("Location" to location)) else Response(url, bytes = png())
        }, 5_000)
        assertNotNull(contentJob { network.load("https://example.test/poster", 80, 40) { false } })
        assertEquals(listOf("https://example.test/poster", "https://example.test/next"), urls)
        for (target in listOf("file:///private", "http://example.test/plain", "https://user:password@example.test/private")) {
            location = target
            urls.clear()
            assertNull(contentJob { network.load("https://other.test/poster", 80, 40) { false } })
            assertEquals(1, urls.size)
        }
    }

    @Test
    fun `redirect loops excessive advertised bytes and excessive streamed bytes fail closed`() {
        var opened = 0
        val loop = UriContentArtwork(context, calls, { url ->
            opened++
            Response(url, 302, headers = mapOf("Location" to "/again"))
        }, 5_000)
        assertNull(contentJob { loop.load("https://example.test/poster", 80, 40) { false } })
        assertEquals(4, opened)
        for (response in listOf(
            Response(URL("https://example.test/poster"), headers = mapOf("Content-Length" to "999999999")),
            Response(URL("https://example.test/poster"), bytes = ByteArray(4 * 1024 * 1024 + 1)),
            Response(URL("https://example.test/poster"), status = 403),
        )) {
            val network = UriContentArtwork(context, calls, { response }, 5_000)
            assertNull(contentJob { network.load(response.url.toString(), 80, 40) { false } })
            assertTrue(response.disconnected)
        }
    }

    @Test
    fun `a stalled network read cannot hold the jobs thread after cancellation or total timeout`() {
        for (cancel in listOf(false, true)) {
            val stopped = AtomicBoolean()
            val release = CountDownLatch(1)
            val closed = CountDownLatch(1)
            val response = object : Response(URL("https://example.test/stalled")) {
                override fun getInputStream(): InputStream = object : InputStream() {
                    override fun read(): Int {
                        if (cancel) stopped.set(true)
                        release.await(2, TimeUnit.SECONDS)
                        return -1
                    }
                    override fun close() { closed.countDown() }
                }
            }
            val network = UriContentArtwork(context, calls, { response }, 150)
            try {
                assertNull(contentJob { network.load(response.url.toString(), 80, 40, stopped::get) })
            } finally { release.countDown() }
            assertTrue(closed.await(2, TimeUnit.SECONDS))
        }
    }

    @Test
    fun `a stopped or timed out outside worker cannot publish an encoded source after the job leaves`() {
        val bytes = png()
        val root = File(context.cacheDir, "content-artwork")
        for (cancel in listOf(false, true)) {
            val stopped = AtomicBoolean()
            val release = CountDownLatch(1)
            val finished = CountDownLatch(1)
            val worker = AtomicReference<Thread>()
            val response = object : Response(URL("https://example.test/late-$cancel")) {
                override fun getInputStream(): InputStream = object : ByteArrayInputStream(bytes) {
                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                        if (cancel) stopped.set(true)
                        check(release.await(2, TimeUnit.SECONDS))
                        return super.read(buffer, offset, length)
                    }
                }
                override fun disconnect() { super.disconnect(); finished.countDown() }
            }
            val network = UriContentArtwork(context, calls, { worker.set(Thread.currentThread()); response }, 150)
            try {
                assertNull(contentJob { network.load(response.url.toString(), 80, 40, stopped::get) })
                contentJob { network.retain(emptySet()) { false } }
            } finally { release.countDown() }
            assertTrue(finished.await(2, TimeUnit.SECONDS))
            worker.get().join(2_000)
            assertFalse(worker.get().isAlive)
            assertTrue(root.listFiles().isNullOrEmpty())
            assertNull(network.load(response.url.toString(), 80, 40) { false })
        }
    }

    private open class Response(
        url: URL,
        private val status: Int = 200,
        private val headers: Map<String, String> = emptyMap(),
        private val bytes: ByteArray = ByteArray(0),
    ) : HttpURLConnection(url) {
        var disconnected = false
        var closed = false
        override fun connect() = Unit
        override fun disconnect() { disconnected = true }
        override fun usingProxy() = false
        override fun getResponseCode() = status
        override fun getHeaderField(name: String): String? = headers[name]
        override fun getInputStream(): InputStream = object : ByteArrayInputStream(bytes) {
            override fun close() { closed = true; super.close() }
        }
    }
}

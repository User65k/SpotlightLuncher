package com.luncher.launcher.content

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import com.luncher.launcher.outside.OutsideCalls
import com.luncher.launcher.outside.AnotherApp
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
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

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
        assertEquals(2, provider.opens)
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
        for ((name, data) in listOf("short" to bytes.copyOf(bytes.size / 2), "bad" to bad, "large" to ByteArray(4 * 1024 * 1024 + 1), "huge" to huge)) {
            val uri = provider.sends(name, data).toString()
            assertNull(name, contentJob { adapter.load(uri, 80, 40) { false } })
        }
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

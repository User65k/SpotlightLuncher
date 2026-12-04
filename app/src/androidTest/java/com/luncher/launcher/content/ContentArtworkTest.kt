package com.luncher.launcher.content

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.luncher.launcher.outside.OutsideCalls
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

/** Real Android HTTP policy, which the JVM's injected HTTP connections cannot exercise. */
@RunWith(AndroidJUnit4::class)
class ContentArtworkTest {
    @Test
    fun publishedHttpArtwork_decodesWithoutSendingAuthenticationOrCookies() {
        val source = Bitmap.createBitmap(32, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val bytes = try {
            ByteArrayOutputStream().use { output ->
                source.compress(Bitmap.CompressFormat.PNG, 100, output)
                output.toByteArray()
            }
        } finally { source.recycle() }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val adapter = UriContentArtwork(context, OutsideCalls())
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5_000
            val response = FutureTask {
                server.accept().use { socket ->
                    socket.soTimeout = 5_000
                    val reader = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                    val request = ArrayList<String>()
                    while (request.size < 100) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        request.add(line)
                    }
                    socket.getOutputStream().apply {
                        write(("HTTP/1.1 200 OK\r\nContent-Type: image/png\r\n" +
                            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII))
                        write(bytes)
                        flush()
                    }
                    request
                }
            }
            // A bounded, loopback-only fixture: no LAN, DNS, installed apps or external service.
            val worker = Thread(response, "artwork-test-server").apply { isDaemon = true; start() }
            var image: Bitmap? = null
            try {
                image = adapter.load("http://127.0.0.1:${server.localPort}/poster", 80, 40) { false }
                assertNotNull("Android must allow an enabled publisher's plain HTTP artwork", image)
                assertEquals(80, checkNotNull(image).width)
                assertEquals(40, image.height)
                assertEquals(Color.RED, image.getPixel(40, 20))
                val headers = response.get(6, TimeUnit.SECONDS)
                assertFalse(headers.any { it.startsWith("Authorization:", ignoreCase = true) })
                assertFalse(headers.any { it.startsWith("Cookie:", ignoreCase = true) })
            } finally {
                image?.recycle()
                server.close()
                worker.join(6_000)
            }
        }
    }
}

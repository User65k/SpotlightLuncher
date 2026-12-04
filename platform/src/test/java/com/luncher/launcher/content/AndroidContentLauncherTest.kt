package com.luncher.launcher.content

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.net.Uri
import com.luncher.domain.content.ContentProgram
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class AndroidContentLauncherTest {

    private val context = LaunchContext(RuntimeEnvironment.getApplication())
    private val launcher = AndroidContentLauncher(context)
    private fun program(uri: String) = ContentProgram(1, "com.movies", "Film", uri)

    @Test
    fun `opens a plain deep link only in its publisher with a new task`() {
        assertTrue(launcher.open(program("movies://play/5")))
        val intent = context.started!!
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("movies://play/5", intent.dataString)
        assertEquals("com.movies", intent.`package`)
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, intent.flags)
    }

    private fun publishActivity(exported: Boolean = true, enabled: Boolean = true, appEnabled: Boolean = true): ComponentName {
        val component = ComponentName("com.movies", "com.movies.PlaybackActivity")
        val application = ApplicationInfo().apply { packageName = component.packageName; this.enabled = appEnabled }
        val packages = shadowOf(context.packageManager)
        packages.installPackage(PackageInfo().apply { packageName = component.packageName; applicationInfo = application })
        packages.addOrUpdateActivity(ActivityInfo().apply {
            packageName = component.packageName
            name = component.className
            applicationInfo = application
            this.exported = exported
            this.enabled = enabled
        })
        return component
    }

    @Test
    fun `preserves a published same-owner explicit activity data MIME type and scalar extras`() {
        val component = publishActivity()
        val supplied = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("movies://play/5"), "video/mp4")
            .setPackage("com.movies").setComponent(component)
            .putExtra("video_id", "episode five").putExtra("resume", true)
            .putExtra("android.intent.extra.START_PLAYBACK", true)
            .putExtra("byte", 2.toByte()).putExtra("short", 3.toShort()).putExtra("char", 'x')
            .putExtra("season", 4).putExtra("position", 8_000L).putExtra("speed", 1.5f).putExtra("rating", 4.25)
        assertTrue(launcher.open(program(supplied.toUri(Intent.URI_INTENT_SCHEME))))
        val intent = context.started!!
        assertEquals(component, intent.component)
        assertEquals("com.movies", intent.`package`)
        assertEquals("movies://play/5", intent.dataString)
        assertEquals("video/mp4", intent.type)
        assertEquals("episode five", intent.getStringExtra("video_id"))
        assertTrue(intent.getBooleanExtra("resume", false))
        assertTrue(intent.getBooleanExtra("android.intent.extra.START_PLAYBACK", false))
        assertEquals(2.toByte(), intent.getByteExtra("byte", 0.toByte()))
        assertEquals(3.toShort(), intent.getShortExtra("short", 0.toShort()))
        assertEquals('x', intent.getCharExtra("char", 'z'))
        assertEquals(4, intent.getIntExtra("season", 0))
        assertEquals(8_000L, intent.getLongExtra("position", 0))
        assertEquals(1.5f, intent.getFloatExtra("speed", 0f), 0f)
        assertEquals(4.25, intent.getDoubleExtra("rating", 0.0), 0.0)
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, intent.flags)
    }

    @Test
    fun `supports a published explicit VIEW whose content is identified only by extras`() {
        val component = publishActivity()
        val supplied = Intent(Intent.ACTION_VIEW).setComponent(component).putExtra("video_id", "five")
        assertTrue(launcher.open(program(supplied.toUri(Intent.URI_INTENT_SCHEME))))
        assertEquals(component, context.started!!.component)
        assertEquals("five", context.started!!.getStringExtra("video_id"))
        assertNull(context.started!!.data)
    }

    @Test
    fun `refuses cross-package explicit components or packages rather than changing the target`() {
        val base = Intent(Intent.ACTION_VIEW, Uri.parse("movies://play/5"))
        for (supplied in listOf(
            Intent(base).setPackage("com.attacker"),
            Intent(base).setComponent(ComponentName("com.attacker", "com.attacker.Screen")),
            Intent(base).setPackage("com.attacker").setComponent(ComponentName("com.movies", "com.movies.PlaybackActivity")),
        )) assertFalse(launcher.open(program(supplied.toUri(Intent.URI_INTENT_SCHEME))))
        assertEquals(0, context.attempts)
    }

    @Test
    fun `refuses non-exported disabled or missing same-owner activities with no implicit fallback`() {
        val missing = ComponentName("com.movies", "com.movies.Missing")
        assertFalse(launcher.open(program(Intent(Intent.ACTION_VIEW, Uri.parse("movies://play/5")).setComponent(missing).toUri(Intent.URI_INTENT_SCHEME))))
        for ((exported, enabled, appEnabled) in listOf(Triple(false, true, true), Triple(true, false, true), Triple(true, true, false))) {
            val component = publishActivity(exported, enabled, appEnabled)
            val supplied = Intent(Intent.ACTION_VIEW, Uri.parse("movies://play/5")).setComponent(component)
            assertFalse(launcher.open(program(supplied.toUri(Intent.URI_INTENT_SCHEME))))
        }
        assertEquals(0, context.attempts)
    }

    @Test
    fun `drops categories task flags grants and reserved control extras but keeps app scalar data`() {
        val supplied = Intent(Intent.ACTION_VIEW, Uri.parse("https://movies.example/film"))
            .setPackage("com.movies")
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
            .putExtra("video_id", "five")
            .putExtra("browser_fallback_url", "file:///private")
            .putExtra(Intent.EXTRA_REFERRER_NAME, "https://spoofed.example")
            .putExtra(Intent.EXTRA_STREAM, "file:///private")
            .putExtra("android.intent.extra.INTENT", "intent://other")
            .putExtra("com.android.browser.application_id", "com.other")
            .putExtra("android.intent.extra.START_PLAYBACK", "not a boolean")
        assertTrue(launcher.open(program(supplied.toUri(Intent.URI_INTENT_SCHEME))))
        val intent = context.started!!
        assertEquals("com.movies", intent.`package`)
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, intent.flags)
        assertNull(intent.component)
        assertNull(intent.selector)
        assertNull(intent.clipData)
        assertNull(intent.categories)
        assertEquals(setOf("video_id"), intent.extras!!.keySet())
    }

    @Test
    fun `refuses selectors whether they target the owner or another package`() {
        for (owner in listOf("com.movies", "com.attacker")) {
            val supplied = Intent(Intent.ACTION_VIEW, Uri.parse("movies://play/5")).apply {
                selector = Intent(Intent.ACTION_VIEW, Uri.parse("movies://play/other"))
                    .setComponent(ComponentName(owner, "$owner.Screen"))
            }
            assertFalse(launcher.open(program(supplied.toUri(Intent.URI_INTENT_SCHEME))))
        }
        assertEquals(0, context.attempts)
    }

    @Test
    fun `bounds app-defined scalar extras and drops nonfinite numbers`() {
        val supplied = Intent(Intent.ACTION_VIEW, Uri.parse("movies://play/5"))
            .putExtra("long_string", "x".repeat(4_097)).putExtra("x".repeat(257), "value")
            .putExtra("nan", Float.NaN).putExtra("infinity", Double.POSITIVE_INFINITY)
            .putExtra("video_id", "five")
        assertTrue(launcher.open(program(supplied.toUri(Intent.URI_INTENT_SCHEME))))
        assertEquals(setOf("video_id"), context.started!!.extras!!.keySet())
        val many = Intent(Intent.ACTION_VIEW, Uri.parse("movies://play/5"))
        repeat(65) { many.putExtra("value_$it", it) }
        assertFalse(launcher.open(program(many.toUri(Intent.URI_INTENT_SCHEME))))
    }

    @Test
    fun `refuses non-view actions file and executable schemes and malformed intents`() {
        val uris = listOf(
            "file:///private/image", "javascript:alert(1)", "data:text/html,hi", "package:com.attacker",
            "intent://play/#Intent;scheme=movies;action=android.intent.action.DELETE;end",
            "intent://play/#Intent;scheme=movies;action=android.intent.action.SEND;end",
            "intent:#Intent;action=android.intent.action.VIEW;end", "intent://broken/#Intent;scheme=movies",
        )
        for (uri in uris) assertFalse(uri, launcher.open(program(uri)))
        assertNull(context.started)
        assertFalse(launcher.open(program("movies://play").copy(packageName = "bad/package")))
    }

    @Test
    fun `missing and forbidden targets fail without trying another package`() {
        for (failure in listOf(ActivityNotFoundException(), SecurityException())) {
            context.failure = failure
            assertFalse(launcher.open(program("movies://play/5")))
        }
        assertEquals(2, context.attempts)
    }

    private class LaunchContext(base: Context) : ContextWrapper(base) {
        var started: Intent? = null
        var failure: RuntimeException? = null
        var attempts = 0
        override fun getApplicationContext(): Context = this
        override fun startActivity(intent: Intent) {
            attempts++
            failure?.let { throw it }
            started = intent
        }
    }
}

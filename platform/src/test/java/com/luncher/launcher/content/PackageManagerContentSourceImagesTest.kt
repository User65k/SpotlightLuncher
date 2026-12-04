package com.luncher.launcher.content

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.Color
import com.luncher.launcher.testing.TV_1080P
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowPackageManager

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = TV_1080P)
class PackageManagerContentSourceImagesTest {
    private val context = RuntimeEnvironment.getApplication()
    private val images = PackageManagerContentSourceImages(context)

    private fun install(logo: Int = 0, icon: Int = android.R.color.black): String {
        val owner = "tv.movies"
        shadowOf(context.packageManager).installPackage(PackageInfo().apply {
            packageName = owner
            applicationInfo = ApplicationInfo().apply {
                packageName = owner
                this.logo = logo
                this.icon = icon
            }
        })
        ShadowPackageManager.resources[owner] = context.resources
        // Robolectric's getApplicationIcon reads its explicit icon map, not ApplicationInfo.icon.
        shadowOf(context.packageManager).setApplicationIcon(owner, context.resources.getDrawable(icon, null))
        return owner
    }

    @Test
    fun `prefers the application logo to its icon and returns a bounded argb bitmap`() {
        val owner = install(logo = android.R.color.white)
        val image = contentJob { images.load(owner, 80) { false } }!!
        assertEquals(80, image.width)
        assertEquals(80, image.height)
        assertEquals(Bitmap.Config.ARGB_8888, image.config)
        assertEquals(Color.WHITE, image.getPixel(40, 40))
    }

    @Test
    fun `application icon is used when no logo is declared`() {
        val owner = install()
        val image = contentJob { images.load(owner, 64) { false } }!!
        assertEquals(Color.BLACK, image.getPixel(32, 32))
    }

    @Test
    fun `a broken application logo falls back to the application icon`() {
        val owner = install(logo = Int.MAX_VALUE)
        val image = contentJob { images.load(owner, 64) { false } }!!
        assertEquals(Color.BLACK, image.getPixel(32, 32))
    }

    @Test
    fun `a missing or malformed publishing package returns no image`() {
        for (owner in listOf("tv.missing", "", "bad/package", " ", "p".repeat(256))) {
            assertNull(contentJob { images.load(owner, 64) { false } })
        }
    }

    @Test
    fun `invalid or oversized output requests allocate no image`() {
        val owner = install()
        for (size in listOf(Int.MIN_VALUE, -1, 0, 513, Int.MAX_VALUE)) {
            assertNull(contentJob { images.load(owner, size) { false } })
        }
        val image = contentJob { images.load(owner, 512) { false } }!!
        assertEquals(512, image.width)
        assertEquals(512, image.height)
    }

    @Test
    fun `loads on main and requests already stopped do no work`() {
        val owner = install()
        assertNull(images.load(owner, 64) { false })
        assertNull(contentJob { images.load(owner, 64) { true } })
    }

    @Test
    fun `cancellation after package lookup drops the image`() {
        val owner = install(logo = android.R.color.white)
        var checks = 0
        assertNull(contentJob { images.load(owner, 64) { ++checks >= 2 } })
    }

    @Test
    fun `cancellation after drawing discards the output instead of falling back to the icon`() {
        val owner = install(logo = android.R.color.white)
        var checks = 0
        assertNull(contentJob { images.load(owner, 64) { ++checks >= 3 } })
    }
}

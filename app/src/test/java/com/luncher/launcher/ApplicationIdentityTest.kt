package com.luncher.launcher

import android.content.Intent
import android.content.pm.PackageManager
import com.luncher.launcher.home.HomeActivity
import com.luncher.launcher.settings.SharePictureActivity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ApplicationIdentityTest {
    private val application = RuntimeEnvironment.getApplication()

    @Test
    fun `the debug application has its own fork identity`() {
        assertEquals("io.github.user65k.spotlightluncher.debug", application.packageName)
        assertEquals("SpotlightLuncher (debug)", application.packageManager.getApplicationLabel(application.applicationInfo))
    }

    @Test
    fun `the application class keeps its upstream namespace`() {
        assertEquals(LuncherApplication::class.java.name, application.applicationInfo.className)
    }

    @Test
    fun `the fork's home entry opens the existing home activity`() {
        assertEntry(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), HomeActivity::class.java.name)
    }

    @Test
    fun `the fork's TV app entry opens the existing home activity`() {
        assertEntry(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER), HomeActivity::class.java.name)
    }

    @Test
    fun `pictures shared to the fork reach the existing share activity`() {
        assertEntry(Intent(Intent.ACTION_SEND).setType("image/png"), SharePictureActivity::class.java.name)
    }

    private fun assertEntry(intent: Intent, activity: String) {
        val resolved = checkNotNull(application.packageManager.resolveActivity(
            intent.setPackage(application.packageName), PackageManager.MATCH_ALL,
        )) { "No activity resolves $intent" }.activityInfo
        assertEquals(application.packageName, resolved.packageName)
        assertEquals(activity, resolved.name)
    }
}

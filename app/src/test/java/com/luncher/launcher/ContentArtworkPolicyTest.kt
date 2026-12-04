package com.luncher.launcher

import android.content.pm.ApplicationInfo
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The URI adapter supports HTTP, but Android also requires the application to opt in. */
@RunWith(RobolectricTestRunner::class)
class ContentArtworkPolicyTest {
    @Test
    fun `the application permits published HTTP artwork from media servers`() {
        val flags = RuntimeEnvironment.getApplication().applicationInfo.flags
        assertTrue("HTTP artwork must not be blocked before the adapter can read it",
            flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC != 0)
    }
}

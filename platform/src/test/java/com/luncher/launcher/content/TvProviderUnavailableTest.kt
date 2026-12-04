package com.luncher.launcher.content

import android.content.pm.ProviderInfo
import android.net.Uri
import android.os.Looper
import com.luncher.domain.content.ContentAccess
import com.luncher.domain.content.ContentCatalog
import com.luncher.launcher.outside.OutsideCalls
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class TvProviderUnavailableTest {

    @Test
    fun `refresh attaches existing listeners when a previously absent provider becomes available`() {
        val context = RuntimeEnvironment.getApplication()
        val adapter = TvProviderContent(context, OutsideCalls())
        val listener = {}
        adapter.addListener(listener)
        assertEquals(ContentAccess.UNAVAILABLE, adapter.access())
        val authority = "android.media.tv"
        val provider = Robolectric.setupContentProvider(TvProviderContentTest.Listings::class.java, authority)
        shadowOf(context.packageManager).addOrUpdateProvider(ProviderInfo().apply {
            this.authority = authority
            packageName = "com.example.listings"
            name = TvProviderContentTest.Listings::class.java.name
            applicationInfo = context.applicationInfo
        })
        shadowOf(context).grantPermissions("android.permission.READ_TV_LISTINGS")
        adapter.refresh()
        assertEquals(ContentAccess.AVAILABLE, adapter.access())
        for (path in listOf("watch_next_program", "channel", "preview_program")) {
            assertEquals(1, shadowOf(context.contentResolver).getContentObservers(Uri.parse("content://$authority/$path")).size)
        }
        assertEquals(emptyList<String>(), provider.queries.toList())
        adapter.removeListener(listener)
    }

    @Test
    fun `a device without a TV provider is safe to read and observe`() {
        val adapter = TvProviderContent(RuntimeEnvironment.getApplication(), OutsideCalls())
        assertEquals(ContentAccess.UNAVAILABLE, adapter.access())
        assertEquals(ContentCatalog(), contentJob { adapter.read { false } })
        var told = 0
        val listener = { told++; Unit }
        adapter.addListener(listener)
        adapter.refresh()
        adapter.refresh()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, told)
        adapter.removeListener(listener)
        assertEquals(ContentAccess.UNAVAILABLE, adapter.access())
    }
}

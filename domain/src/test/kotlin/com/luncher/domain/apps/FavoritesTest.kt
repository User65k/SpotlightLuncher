package com.luncher.domain.apps

import com.luncher.domain.apps.FakeInstalledApps.Companion.app
import com.luncher.domain.apps.FakeInstalledApps.Companion.homeApp
import com.luncher.domain.arrange.MoveSession
import com.luncher.domain.layout.Direction
import com.luncher.domain.layout.TileLayouts
import com.luncher.domain.appearance.TileGeometry
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class FavoritesTest {

    private fun id(name: String) = app(name).launchable
    private val installed = listOf(app("a"), app("b"), app("c"), app("d"))
    private fun arranged(saved: AppArrangement = AppArrangement.NONE, apps: List<InstalledApp> = installed) =
        homeApps(apps, "launcher", saved, emptyMap(), Locale.ENGLISH)
    private fun saved(first: List<String>, second: List<String> = emptyList()) =
        AppArrangement(null, emptyList(), first.map(::id), second.map(::id))

    @Test
    fun `nothing arranged has no favorites`() {
        assertEquals(emptyList<LaunchableApp>(), AppArrangement.NONE.favorites)
        assertEquals(emptyList<HomeApp>(), arranged().secondFavorites)
    }

    @Test
    fun `favorites follow their own two orders not the grid`() {
        val saved = saved(listOf("c", "a"), listOf("d", "b")).copy(order = listOf(id("b"), id("a"), id("d"), id("c")))
        val apps = arranged(saved)
        assertEquals(listOf(homeApp("c"), homeApp("a")), apps.favorites)
        assertEquals(listOf(homeApp("d"), homeApp("b")), apps.secondFavorites)
        assertEquals(saved, apps.arrangement)
        assertSame(apps.shown.single { it.launchable == id("c") }, apps.favorites.first())
    }

    @Test
    fun `stored duplicates keep the first occurrence across both lines including absent apps`() {
        val apps = arranged(saved(listOf("c", "c", "away"), listOf("c", "b", "away", "b")))
        assertEquals(listOf(id("c"), id("away")), apps.arrangement.favorites)
        assertEquals(listOf(id("b")), apps.arrangement.secondFavorites)
    }

    @Test
    fun `hidden favorites stay saved and return in both lines when shown`() {
        val saved = saved(listOf("c", "a"), listOf("b", "d"))
        val hidden = arranged(saved).hide(homeApp("c")).hide(homeApp("b"))
        assertEquals(listOf(homeApp("a")), hidden.favorites)
        assertEquals(listOf(homeApp("d")), hidden.secondFavorites)
        assertEquals(saved.favorites, hidden.arrangement.favorites)
        assertEquals(saved.secondFavorites, hidden.arrangement.secondFavorites)
        val restored = arranged(hidden.arrangement).show(homeApp("c")).show(homeApp("b"))
        assertEquals(listOf(homeApp("c"), homeApp("a")), restored.favorites)
        assertEquals(listOf(homeApp("b"), homeApp("d")), restored.secondFavorites)
        assertNull(restored.arrangement.order)
    }

    @Test
    fun `uninstalled favorites return in their saved lines and positions`() {
        val saved = saved(listOf("c", "a"), listOf("d", "b"))
        val away = arranged(saved, listOf(app("a"), app("b")))
        assertEquals(listOf(homeApp("a")), away.favorites)
        assertEquals(listOf(homeApp("b")), away.secondFavorites)
        assertEquals(saved, away.arrangement)
        assertEquals(saved, arranged(away.arrangement).arrangement)
    }

    @Test
    fun `favorite appends only to the first line and leaves grid automatic`() {
        val apps = arranged(saved(listOf("c"), listOf("b")))
        val added = apps.favorite(homeApp("a"))
        assertEquals(listOf(id("c"), id("a")), added.favorites)
        assertEquals(listOf(id("b")), added.secondFavorites)
        assertNull(added.order)
        assertEquals(apps.arrangement, apps.favorite(homeApp("b")))
        assertEquals(apps.arrangement, apps.favorite(homeApp("c")))
    }

    @Test
    fun `unfavorite removes from either line without changing others`() {
        val apps = arranged(saved(listOf("c", "a"), listOf("d", "b")))
        assertEquals(listOf(id("a")), apps.unfavorite(homeApp("c")).favorites)
        assertEquals(listOf(id("d")), apps.unfavorite(homeApp("b")).secondFavorites)
        assertEquals(apps.arrangement.secondFavorites, apps.unfavorite(homeApp("c")).secondFavorites)
        val notFavorite = arranged(saved(listOf("c")))
        assertEquals(notFavorite.arrangement, notFavorite.unfavorite(homeApp("b")))
    }

    @Test
    fun `withFavorites reorders and transfers shown apps first occurrence wins`() {
        val apps = arranged(saved(listOf("c", "a"), listOf("b")))
        val changed = apps.withFavorites(listOf(homeApp("b"), homeApp("b")), listOf(homeApp("b"), homeApp("a")))
        assertEquals(saved(listOf("b"), listOf("a")), changed)
    }

    @Test
    fun `withFavorites keeps hidden and absent entries after their nearest retained anchor`() {
        val saved = saved(listOf("c", "away", "a", "d"), listOf("other", "b"))
        val apps = arranged(saved.copy(hidden = listOf(id("d"))))
        val changed = apps.withFavorites(listOf(homeApp("c")), listOf(homeApp("a"), homeApp("b")))
        assertEquals(listOf(id("c"), id("away"), id("d")), changed.favorites)
        assertEquals(listOf(id("other"), id("a"), id("b")), changed.secondFavorites)
        val restored = arranged(changed, installed + app("away") + app("other")).show(homeApp("d"))
        assertEquals(listOf(homeApp("c"), homeApp("away"), homeApp("d")), restored.favorites)
    }

    @Test
    fun `withFavorites preserves unavailable entries even with no shown favorites left`() {
        val apps = arranged(saved(listOf("away", "a"), listOf("b", "other")).copy(hidden = listOf(id("b"))))
        val changed = apps.withFavorites(emptyList(), emptyList())
        assertEquals(listOf(id("away")), changed.favorites)
        assertEquals(listOf(id("b"), id("other")), changed.secondFavorites)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `favorite rejects a hidden app`() {
        arranged(saved(emptyList()).copy(hidden = listOf(id("b")))).favorite(homeApp("b"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `withFavorites rejects a hidden app in the second line`() {
        arranged(saved(emptyList()).copy(hidden = listOf(id("b")))).withFavorites(emptyList(), listOf(homeApp("b")))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `withFavorites rejects an app not installed`() {
        arranged().withFavorites(listOf(homeApp("away")), emptyList())
    }

    @Test
    fun `favorites activity rename is reconciled independently of a current grid identity`() {
        val renamed = app("c").copy(launchable = LaunchableApp(id("c").packageName, ".New"))
        val saved = saved(listOf("c", "a"), listOf("b")).copy(order = listOf(renamed.launchable, id("a"), id("b")))
        val apps = arranged(saved, listOf(renamed, app("a"), app("b")))
        assertEquals(listOf(renamed.launchable, id("a")), apps.arrangement.favorites)
        assertEquals(renamed, apps.favorites.first().installed)
    }

    @Test
    fun `second line activity rename does not require a grid order`() {
        val renamed = app("b").copy(launchable = LaunchableApp(id("b").packageName, ".New"))
        val apps = arranged(saved(listOf("a"), listOf("b")), listOf(app("a"), renamed))
        assertEquals(listOf(renamed.launchable), apps.arrangement.secondFavorites)
        assertNull(apps.arrangement.order)
    }

    @Test
    fun `favorites do not guess an ambiguous rename`() {
        val one = app("b").copy(launchable = LaunchableApp(id("b").packageName, ".One"))
        val two = one.copy(launchable = LaunchableApp(id("b").packageName, ".Two"))
        val apps = arranged(saved(emptyList(), listOf("b")), listOf(one, two))
        assertEquals(emptyList<LaunchableApp>(), apps.arrangement.secondFavorites)
    }

    @Test
    fun `obsolete favorite activity is dropped when another favorite names the current activity`() {
        val old = LaunchableApp(id("b").packageName, ".Old")
        val apps = arranged(saved(listOf("b")).copy(secondFavorites = listOf(old)))
        assertEquals(listOf(id("b")), apps.arrangement.favorites)
        assertEquals(emptyList<LaunchableApp>(), apps.arrangement.secondFavorites)
    }

    @Test
    fun `favorites use the same customized HomeApp as the grid`() {
        val apps = homeApps(installed, "launcher", saved(listOf("c")), mapOf(id("c") to AppCustomization(name = "Zed")), Locale.ENGLISH)
        assertEquals("Zed", apps.favorites.single().name)
        assertSame(apps.shown.last(), apps.favorites.single())
    }

    @Test
    fun `moving in the grid preserves both favorite orders`() {
        val apps = arranged(saved(listOf("c", "a"), listOf("d", "b")))
        val moving = MoveSession(apps, homeApp("a"), TileLayouts(TileGeometry(), 1f).moves(4, 864))
        moving.move(Direction.RIGHT)
        assertEquals(apps.arrangement.favorites, moving.arranged().arrangement.favorites)
        assertEquals(apps.arrangement.secondFavorites, moving.arranged().arrangement.secondFavorites)
    }
}

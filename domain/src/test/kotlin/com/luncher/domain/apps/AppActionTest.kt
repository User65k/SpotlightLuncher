package com.luncher.domain.apps

import com.luncher.domain.apps.FakeInstalledApps.Companion.app
import com.luncher.domain.apps.FakeInstalledApps.Companion.homeApp
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class AppActionTest {

    private fun arranged(vararg names: String, hidden: List<String> = emptyList()) = homeApps(
        (names.toList() + hidden).map { app(it) }, "com.luncher.launcher",
        AppArrangement(order = null, hidden = hidden.map { app(it).launchable }), emptyMap(), Locale.ENGLISH,
    )

    @Test
    fun `offers moving, hiding, adding a favorite, renaming the app and a picture for its tile, and its info`() {
        assertEquals(
            listOf(AppMenuEntry(AppAction.Move), AppMenuEntry(AppAction.Hide), AppMenuEntry(AppAction.AddFavorite), AppMenuEntry(AppAction.Rename), AppMenuEntry(AppAction.TileBanner), AppMenuEntry(AppAction.Info)),
            appActions(arranged("a", "b"), homeApp("a"), hasAppInfo = true),
        )
    }

    // Hidden apps aren't among those it moves between.
    @Test
    fun `offers no grid move with no other app shown`() {
        assertEquals(
            listOf(AppMenuEntry(AppAction.Hide), AppMenuEntry(AppAction.AddFavorite), AppMenuEntry(AppAction.Rename), AppMenuEntry(AppAction.TileBanner), AppMenuEntry(AppAction.Info)),
            appActions(arranged("a", hidden = listOf("b")), homeApp("a"), hasAppInfo = true),
        )
    }

    @Test
    fun `lists the app's info, unavailable, where the device has no page for it`() {
        assertEquals(
            listOf(AppMenuEntry(AppAction.Move), AppMenuEntry(AppAction.Hide), AppMenuEntry(AppAction.AddFavorite), AppMenuEntry(AppAction.Rename), AppMenuEntry(AppAction.TileBanner), AppMenuEntry(AppAction.Info, available = false)),
            appActions(arranged("a", "b"), homeApp("a"), hasAppInfo = false),
        )
    }

    @Test
    fun `with no other app shown and no page for its info, grid move and info are unavailable`() {
        assertEquals(
            listOf(AppMenuEntry(AppAction.Hide), AppMenuEntry(AppAction.AddFavorite), AppMenuEntry(AppAction.Rename), AppMenuEntry(AppAction.TileBanner), AppMenuEntry(AppAction.Info, available = false)),
            appActions(arranged("a", hidden = listOf("b")), homeApp("a"), hasAppInfo = false),
        )
    }

    @Test
    fun `a grid favorite offers removal instead of addition`() {
        val saved = AppArrangement(null, emptyList(), secondFavorites = listOf(app("a").launchable))
        val apps = homeApps(listOf(app("a"), app("b")), "launcher", saved, emptyMap(), Locale.ENGLISH)
        assertEquals(
            listOf(AppAction.Move, AppAction.Hide, AppAction.RemoveFavorite, AppAction.Rename, AppAction.TileBanner, AppAction.Info),
            appActions(apps, homeApp("a"), hasAppInfo = true).map { it.action },
        )
    }

    @Test
    fun `a favorites menu always offers moving and removal but not hiding`() {
        val apps = arranged("a")
        val appsWithFavorite = homeApps(listOf(app("a")), "launcher", apps.favorite(homeApp("a")), emptyMap(), Locale.ENGLISH)
        assertEquals(
            listOf(AppMenuEntry(AppAction.Move), AppMenuEntry(AppAction.RemoveFavorite), AppMenuEntry(AppAction.Rename), AppMenuEntry(AppAction.TileBanner), AppMenuEntry(AppAction.Info, available = false)),
            appActions(appsWithFavorite, homeApp("a"), hasAppInfo = false, inFavorites = true),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `is for a shown app only`() {
        appActions(arranged("a", hidden = listOf("b")), homeApp("b"), hasAppInfo = true)
    }
}

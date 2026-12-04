package com.luncher.domain.arrange

import com.luncher.domain.apps.AppArrangement
import com.luncher.domain.apps.FakeInstalledApps.Companion.app
import com.luncher.domain.apps.FakeInstalledApps.Companion.homeApp
import com.luncher.domain.apps.HomeApp
import com.luncher.domain.apps.homeApps
import com.luncher.domain.layout.Direction
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoriteMoveSessionTest {

    private fun arranged(first: List<String>, second: List<String>) = homeApps(
        listOf("a", "b", "c", "d", "e").map { app(it) }, "launcher",
        AppArrangement(null, emptyList(), first.map { app(it).launchable }, second.map { app(it).launchable }),
        emptyMap(), Locale.ENGLISH,
    )
    private fun moving(held: String, first: List<String> = listOf("a", "b", "c"), second: List<String> = listOf("d", "e")) =
        FavoriteMoveSession(arranged(first, second), homeApp(held))
    private fun names(apps: List<HomeApp>) = apps.map { it.name.lowercase(Locale.ENGLISH) }

    @Test
    fun `starts at the held app's line and local index with no move`() {
        val move = moving("e")
        assertEquals(1, move.heldRow)
        assertEquals(1, move.heldIndex)
        assertFalse(move.moved)
        assertEquals(arranged(listOf("a", "b", "c"), listOf("d", "e")).arrangement, move.arrangement())
    }

    @Test
    fun `left and right swap neighbors without changing the other line`() {
        val move = moving("b")
        assertTrue(move.move(Direction.RIGHT))
        assertEquals(listOf("a", "c", "b"), names(move.first))
        assertEquals(listOf("d", "e"), names(move.second))
        assertTrue(move.move(Direction.LEFT))
        assertEquals(listOf("a", "b", "c"), names(move.first))
        assertTrue(move.moved)
    }

    @Test
    fun `horizontal edges never wrap between lines`() {
        val move = moving("c")
        assertFalse(move.move(Direction.RIGHT))
        assertFalse(move.moved)
        val second = moving("d")
        assertFalse(second.move(Direction.LEFT))
        assertFalse(second.moved)
    }

    @Test
    fun `down inserts at the corresponding index without replacing the other app`() {
        val move = moving("b")
        assertTrue(move.move(Direction.DOWN))
        assertEquals(listOf("a", "c"), names(move.first))
        assertEquals(listOf("d", "b", "e"), names(move.second))
        assertEquals(1, move.heldRow)
        assertEquals(1, move.heldIndex)
        assertFalse(move.move(Direction.DOWN))
        assertTrue(move.move(Direction.UP))
        assertEquals(listOf("a", "b", "c"), names(move.first))
        assertEquals(listOf("d", "e"), names(move.second))
    }

    @Test
    fun `transfer to a shorter line clamps to its end`() {
        val move = moving("c", second = listOf("d"))
        assertTrue(move.move(Direction.DOWN))
        assertEquals(listOf("d", "c"), names(move.second))
        assertEquals(1, move.heldIndex)
    }

    @Test
    fun `one favorite can move into an empty second line and back`() {
        val move = moving("a", listOf("a"), emptyList())
        assertFalse(move.move(Direction.UP))
        assertTrue(move.move(Direction.DOWN))
        assertEquals(emptyList<String>(), names(move.first))
        assertEquals(listOf("a"), names(move.second))
        assertTrue(move.move(Direction.UP))
        assertEquals(listOf("a"), names(move.first))
        assertEquals(emptyList<String>(), names(move.second))
    }

    @Test
    fun `up inserts into an empty first line`() {
        val move = moving("e", emptyList(), listOf("d", "e"))
        assertTrue(move.move(Direction.UP))
        assertEquals(listOf("e"), names(move.first))
        assertEquals(listOf("d"), names(move.second))
        assertEquals(0, move.heldRow)
        assertEquals(0, move.heldIndex)
    }

    @Test
    fun `moves keep live lists but do not mutate the start or a saved snapshot`() {
        val start = arranged(listOf("a", "b", "c"), listOf("d", "e"))
        val move = FavoriteMoveSession(start, homeApp("b"))
        val first = move.first
        val second = move.second
        val saved = move.arrangement()
        repeat(100) {
            assertTrue(move.move(Direction.DOWN))
            assertTrue(move.move(Direction.UP))
        }
        move.move(Direction.RIGHT)
        assertSame(first, move.first)
        assertSame(second, move.second)
        assertEquals(listOf("a", "b", "c"), names(start.favorites))
        assertEquals(start.arrangement, saved)
        assertEquals(listOf("a", "c", "b"), move.arrangement().favorites.map { it.packageName.substringAfterLast('.') })
    }

    @Test
    fun `committing moves preserves grid hidden and unavailable favorites`() {
        val start = homeApps(listOf(app("a"), app("b")), "launcher",
            AppArrangement(listOf(app("b").launchable), listOf(app("hidden").launchable),
                listOf(app("a").launchable, app("away").launchable), listOf(app("b").launchable)), emptyMap(), Locale.ENGLISH)
        val move = FavoriteMoveSession(start, homeApp("a"))
        move.move(Direction.DOWN)
        val saved = move.arrangement()
        assertEquals(start.arrangement.order, saved.order)
        assertEquals(start.arrangement.hidden, saved.hidden)
        assertEquals(listOf(app("away").launchable), saved.favorites)
        assertEquals(listOf(app("a").launchable, app("b").launchable), saved.secondFavorites)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a shown app not in either favorites line cannot move`() {
        moving("e", listOf("a"), listOf("b"))
    }
}

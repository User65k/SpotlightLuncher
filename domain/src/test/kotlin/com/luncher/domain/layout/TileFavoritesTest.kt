package com.luncher.domain.layout

import com.luncher.domain.appearance.AppName
import com.luncher.domain.appearance.TileGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TileFavoritesTest {

    private val layouts = TileLayouts(TileGeometry(), pixelsPerDp = 1f)
    private fun tiles(first: Int, second: Int, editing: Boolean = false) = layouts.favorites(first, second, 864, 380, editing)

    @Test
    fun `favorites have grid tile sizes at every width and density`() {
        for (density in listOf(1f, 1.33125f, 2f)) {
            for (width in listOf(0, 320, 864, 1728)) {
                val layouts = TileLayouts(TileGeometry(), density)
                val favorites = layouts.favorites(12, 7, width, 0)
                assertEquals(layouts.tileSize(width), TileSize(favorites.tileWidth, favorites.tileHeight))
            }
        }
    }

    @Test
    fun `long lines scroll horizontally and never wrap`() {
        val tiles = tiles(12, 7)
        assertEquals(0, tiles.row(11))
        assertEquals(1, tiles.row(12))
        assertEquals(22, tiles.slot(11))
        assertEquals(0, tiles.slot(12))
        assertEquals(tiles.top(0), tiles.top(11))
        assertEquals(tiles.left(0), tiles.left(12))
        assertTrue(tiles.contentWidth > 864)
        assertEquals(tiles.left(11) + tiles.tileWidth, tiles.contentWidth)
    }

    @Test
    fun `rows share gap and leave room for names including below the last line`() {
        val layouts = TileLayouts(TileGeometry(appName = AppName.ALWAYS), 2f, nameHeight = 43)
        val tiles = layouts.favorites(2, 1, 1728, 0)
        assertEquals(tiles.tileHeight + 43 + layouts.gap, tiles.top(2) - tiles.top(0))
        assertEquals(tiles.top(2) + tiles.tileHeight + 43, tiles.contentHeight)
    }

    @Test
    fun `an empty second line takes no room except while editing`() {
        val tiles = tiles(2, 0)
        assertEquals(tiles.tileHeight, tiles.contentHeight)
        val editing = tiles(2, 0, editing = true)
        assertEquals(2 * editing.tileHeight + layouts.gap, editing.contentHeight)
    }

    @Test
    fun `an empty first line compacts the second visually but keeps its logical row`() {
        val tiles = tiles(0, 2)
        assertEquals(1, tiles.row(0))
        assertEquals(0, tiles.top(0))
        assertEquals(tiles.tileHeight, tiles.contentHeight)
        val editing = tiles(0, 2, editing = true)
        assertEquals(editing.tileHeight + layouts.gap, editing.top(0))
        assertEquals(2 * editing.tileHeight + layouts.gap, editing.contentHeight)
    }

    @Test
    fun `no favorites take no room but editing reserves both insertion rows`() {
        assertEquals(0, tiles(0, 0).contentHeight)
        assertEquals(2 * tiles(0, 0).tileHeight + layouts.gap, tiles(0, 0, true).contentHeight)
    }

    @Test
    fun `left and right stop at the edges of each line`() {
        val tiles = tiles(3, 2)
        assertNull(tiles.indexToward(2, Direction.RIGHT))
        assertNull(tiles.indexToward(3, Direction.LEFT))
        assertEquals(1, tiles.indexToward(0, Direction.RIGHT))
        assertEquals(3, tiles.indexToward(4, Direction.LEFT))
        assertTrue(tiles.atEdge(2, Direction.RIGHT))
        assertFalse(tiles.atEdge(1, Direction.RIGHT))
    }

    @Test
    fun `up and down select the corresponding tile clamped to the shorter line`() {
        val tiles = tiles(4, 2)
        assertEquals(5, tiles.indexToward(3, Direction.DOWN))
        assertEquals(1, tiles.indexToward(5, Direction.UP))
        assertNull(tiles.indexToward(2, Direction.UP))
        assertNull(tiles.indexToward(4, Direction.DOWN))
    }

    @Test
    fun `an empty editing row is a move target but never a focus index`() {
        val tiles = tiles(1, 0, true)
        assertNull(tiles.indexToward(0, Direction.DOWN))
        assertTrue(tiles.atEdge(0, Direction.DOWN))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `counts cannot be negative`() {
        tiles(-1, 2)
    }
}

package com.luncher.launcher.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import com.luncher.domain.appearance.AppName
import com.luncher.domain.appearance.Corners
import com.luncher.domain.apps.AppCustomization
import com.luncher.domain.apps.Banner
import com.luncher.domain.apps.FakeAppImages
import com.luncher.domain.apps.FakeInstalledApps.Companion.app
import com.luncher.domain.apps.FakePreparedTiles
import com.luncher.domain.apps.HomeApp
import com.luncher.domain.apps.LaunchableApp
import com.luncher.domain.apps.PreparedTileImages
import com.luncher.domain.apps.PreparedTiles
import com.luncher.domain.apps.ShapeMasks
import com.luncher.domain.apps.TileDrawing
import com.luncher.domain.apps.TileFocusShape
import com.luncher.domain.apps.TileImage
import com.luncher.domain.apps.TileLook
import com.luncher.domain.apps.TileMask
import com.luncher.domain.apps.TileRead
import com.luncher.domain.apps.bannerFor
import com.luncher.domain.jobs.ManualJobs
import com.luncher.domain.layout.TileSize
import com.luncher.domain.pictures.FakePreparedPictures
import com.luncher.domain.pictures.PictureId
import com.luncher.launcher.testing.TV_1080P
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-$TV_1080P")
class SharedTileImageTest {
    private val context = RuntimeEnvironment.getApplication()
    private val own = HomeApp(app("news"))
    private val picture = own.copy(customization = AppCustomization(image = TileImage(
        PictureId("beach"), look = TileLook(focus = TileFocusShape.SHAPE),
    )))
    private val size = TileSize(160, 90)
    private val jobs = ManualJobs()
    private val copies = FakePreparedPictures()
    private val preparedImages = mutableListOf<Bitmap>()
    private val preparedMasks = mutableListOf<ShapeMasks<Bitmap>>()
    private val kept = FakePreparedTiles(copies, jobs, { image ->
        ShapeMasks(
            TileMask(bitmap(image.width / 2, image.height / 2), -1, -1),
            TileMask(bitmap(image.width / 2, image.height / 2), -2, -2),
        ).also { preparedMasks += it }
    }) { drawing ->
        bitmap(drawing.size.width, drawing.size.height, Color.RED).also { preparedImages += it }
    }
    private var reads = 0
    private val tiles = PreparedTileImages(copies, object : PreparedTiles<Bitmap> by kept {
        override fun read(app: LaunchableApp, drawing: TileDrawing): TileRead<Bitmap> {
            reads++
            return kept.read(app, drawing)
        }
    }, jobs, { it() })
    private val images = FakeAppImages<Bitmap> { _, _, width, height -> bitmap(width, height, Color.BLUE) }

    private fun bitmap(width: Int, height: Int, color: Int = Color.WHITE): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    private fun tile(
        app: HomeApp = own,
        sharedImage: SharedTileImage = SharedTileImage(),
        paints: TilePaints = TilePaints(context),
    ) = AppTileView(context, app, images, tiles, paints, sharedImage)

    private fun AppTileView.resize(size: TileSize = this@SharedTileImageTest.size) {
        measure(View.MeasureSpec.makeMeasureSpec(size.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(size.height, View.MeasureSpec.EXACTLY))
        layout(0, 0, size.width, size.height)
    }

    private fun drawing(size: TileSize = this.size) = (bannerFor(picture) as Banner.Picture).drawing(size)

    private fun pair(app: HomeApp = own): Pair<AppTileView, AppTileView> {
        val grid = tile(app).apply { resize() }
        val favorite = tile(app.copy(), grid.sharedImage).apply { resize() }
        return grid to favorite
    }

    private fun follow(pair: Pair<AppTileView, AppTileView>) {
        pair.first.followPreparing()
        pair.second.followPreparing()
    }

    private fun AppTileView.drawn(): Bitmap = bitmap(width, height, Color.TRANSPARENT).also { draw(Canvas(it)) }

    @Test
    fun `equal apps in grid and favorites render once and share all parts`() {
        val (grid, favorite) = pair()

        assertEquals(1, images.rendered.size)
        assertSame(grid.sharedImage, favorite.sharedImage)
        assertSame(grid.parts, favorite.parts)
        assertSame(grid.parts!!.image, favorite.parts!!.image)
        assertEquals(0, reads)
    }

    @Test
    fun `omitting the final argument keeps each view's image independent`() {
        val grid = AppTileView(context, own, images, tiles, TilePaints(context)).apply { resize() }
        val favorite = AppTileView(context, own, images, tiles, TilePaints(context)).apply { resize() }

        assertNotSame(grid.sharedImage, favorite.sharedImage)
        assertNotSame(grid.parts, favorite.parts)
        assertNotSame(grid.parts!!.image, favorite.parts!!.image)
        assertEquals(2, images.rendered.size)
    }

    @Test
    fun `a new size renders once for both views and no size does not discard the shared image`() {
        val (grid, favorite) = pair()
        val previous = grid.parts
        val wider = TileSize(200, 112)

        grid.resize(wider)
        favorite.resize(wider)

        assertEquals(2, images.rendered.size)
        assertNotSame(previous, grid.parts)
        assertSame(grid.parts, favorite.parts)
        assertEquals(wider.width, grid.parts!!.image.width)
        assertEquals(wider.height, grid.parts!!.image.height)
        grid.resize(TileSize(0, 0))
        assertNull(grid.parts)
        grid.resize(wider)
        assertSame(grid.parts, favorite.parts)
        assertEquals(2, images.rendered.size)
    }

    @Test
    fun `a ready picture and its prepared masks are read only once for both views`() {
        kept.kept[picture.launchable] = drawing()
        kept.seeThrough += picture.customization.image!!.picture!!

        val (grid, favorite) = pair(picture)

        assertEquals(1, reads)
        assertEquals(1, preparedImages.size)
        assertEquals(1, preparedMasks.size)
        assertTrue(images.rendered.isEmpty())
        assertSame(preparedImages.single(), grid.parts!!.image)
        assertSame(grid.parts, favorite.parts)
        assertFalse(grid.parts!!.castsOutlineShadow)
        assertTrue(grid.parts!!.followsFocus)
    }

    @Test
    fun `preparing completion refreshes once and each view adopts the new parts`() {
        kept.seeThrough += picture.customization.image!!.picture!!
        tiles.prepare(mapOf(picture.launchable to drawing()))
        val pair = pair(picture)
        val fallback = pair.first.parts
        follow(pair)
        assertEquals(1, images.rendered.size)
        assertEquals(1, reads)

        jobs.runAll()
        pair.first.followPreparing()
        val ready = pair.first.parts
        assertNotSame(fallback, ready)
        assertSame(fallback, pair.second.parts)
        pair.second.followPreparing()
        follow(pair)

        assertSame(ready, pair.second.parts)
        assertFalse(pair.second.parts!!.castsOutlineShadow)
        assertEquals(2, reads)
        assertEquals(1, preparedImages.size)
        assertEquals(1, preparedMasks.size)
        assertEquals(1, images.rendered.size)
    }

    @Test
    fun `both views adopt completion even if only one saw preparing begin`() {
        kept.seeThrough += picture.customization.image!!.picture!!
        kept.kept[picture.launchable] = drawing()
        val pair = pair(picture)
        val previous = pair.first.parts
        kept.kept.clear()
        assertTrue(tiles.save(picture.launchable, drawing()) {})
        pair.first.followPreparing()
        assertSame(previous, pair.first.parts)

        jobs.runAll()
        pair.first.followPreparing()
        pair.second.followPreparing()

        assertNotSame(previous, pair.first.parts)
        assertSame(pair.first.parts, pair.second.parts)
        assertEquals(2, reads)
        assertEquals(2, preparedImages.size)
        assertEquals(2, preparedMasks.size)
        assertFalse(pair.second.parts!!.castsOutlineShadow)
        assertTrue(images.rendered.isEmpty())
    }

    @Test
    fun `a new size falls back once then reads its newly prepared picture once`() {
        kept.kept[picture.launchable] = drawing()
        val pair = pair(picture)
        val wider = TileSize(200, 112)
        tiles.prepare(mapOf(picture.launchable to drawing(wider)))
        pair.first.resize(wider)
        pair.second.resize(wider)
        assertEquals(1, images.rendered.size)
        assertEquals(2, reads)
        assertSame(pair.first.parts, pair.second.parts)

        jobs.runAll()
        follow(pair)

        assertEquals(3, reads)
        assertEquals(2, preparedImages.size)
        assertSame(pair.first.parts, pair.second.parts)
        assertEquals(wider.width, pair.first.parts!!.image.width)
        assertEquals(wider.height, pair.first.parts!!.image.height)
    }

    @Test
    fun `an unreadable prepared picture repairs once without a reentrant duplicate read`() {
        kept.kept[picture.launchable] = drawing()
        kept.damaged += picture.launchable
        val grid = tile(picture)
        val favorite = tile(picture, grid.sharedImage)
        tiles.addListener { grid.followPreparing(); favorite.followPreparing() }

        grid.resize()
        favorite.resize()
        assertEquals(1, reads)
        assertEquals(1, images.rendered.size)
        assertTrue(tiles.preparing(picture.launchable))
        assertSame(grid.parts, favorite.parts)

        jobs.runAll()

        assertEquals(2, reads)
        assertEquals(1, preparedImages.size)
        assertEquals(1, images.rendered.size)
        assertSame(grid.parts, favorite.parts)
        assertEquals(Color.RED, favorite.parts!!.image.getPixel(80, 45))
    }

    @Test
    fun `failed preparing refreshes the shared fallback once and does not retry on later notifications`() {
        kept.failing += picture.launchable
        tiles.prepare(mapOf(picture.launchable to drawing()))
        val pair = pair(picture)
        val previous = pair.first.parts

        jobs.runAll()
        follow(pair)
        val fallback = pair.first.parts
        follow(pair)
        follow(pair)

        assertFalse(tiles.preparing(picture.launchable))
        assertNotSame(previous, fallback)
        assertSame(fallback, pair.second.parts)
        assertEquals(2, reads)
        assertEquals(2, images.rendered.size)
        assertTrue(preparedImages.isEmpty())
    }

    @Test
    fun `a renamed updated or customized app gets a fresh grid state for its new favorite`() {
        val (oldGrid, oldFavorite) = pair()
        val oldParts = oldGrid.parts
        val replacements = listOf(
            own.copy(customization = AppCustomization(name = "Renamed")),
            own.copy(installed = own.installed.copy(updated = own.installed.updated + 1)),
            picture,
        )

        for (replacement in replacements) {
            val (grid, favorite) = pair(replacement)
            assertNotSame(oldGrid.sharedImage, grid.sharedImage)
            assertNotSame(oldParts, grid.parts)
            assertSame(grid.sharedImage, favorite.sharedImage)
            assertSame(grid.parts, favorite.parts)
        }

        assertEquals(4, images.rendered.size)
        assertSame(oldParts, oldFavorite.parts)
    }

    @Test
    fun `reusing a helper with a changed HomeApp cannot return the previous image`() {
        val grid = tile().apply { resize() }
        val previous = grid.parts
        val renamed = own.copy(customization = AppCustomization(name = "Renamed"))
        val replacement = tile(renamed, grid.sharedImage).apply { resize() }
        val favorite = tile(renamed.copy(), replacement.sharedImage).apply { resize() }

        assertEquals(2, images.rendered.size)
        assertNotSame(previous, replacement.parts)
        assertSame(replacement.parts, favorite.parts)
        assertSame(previous, grid.parts)
    }

    @Test
    fun `focus held state corners and appearance stay independent of shared parts`() {
        val gridPaints = TilePaints(context).apply { names = AppName.OFF; corners = Corners.Radius(0) }
        val favoritePaints = TilePaints(context).apply { names = AppName.OFF; corners = Corners.Radius(0) }
        val grid = tile(paints = gridPaints).apply { resize() }
        val favorite = tile(sharedImage = grid.sharedImage, paints = favoritePaints).apply { resize() }
        val parts = grid.parts
        val resting = favorite.drawn()

        grid.requestFocusFromTouch()
        grid.held = true
        assertTrue(grid.isFocused)
        assertFalse(favorite.isFocused)
        assertFalse(favorite.held)
        assertFalse(grid.drawn().sameAs(resting))
        assertTrue(favorite.drawn().sameAs(resting))
        grid.held = false
        gridPaints.framed = false
        gridPaints.corners = Corners.Radius(16)
        grid.restyle()

        assertFalse(grid.drawn().sameAs(resting))
        assertTrue(favorite.drawn().sameAs(resting))
        assertSame(parts, grid.parts)
        assertSame(parts, favorite.parts)
        assertEquals(1, images.rendered.size)
    }
}

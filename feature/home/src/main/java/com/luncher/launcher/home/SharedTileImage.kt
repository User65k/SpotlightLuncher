package com.luncher.launcher.home

import android.graphics.Bitmap
import com.luncher.domain.apps.AppImages
import com.luncher.domain.apps.Banner
import com.luncher.domain.apps.HomeApp
import com.luncher.domain.apps.PreparedTileImages
import com.luncher.domain.apps.bannerFor
import com.luncher.domain.layout.TileSize
import com.luncher.launcher.ui.TilePainter
import com.luncher.launcher.ui.TileParts

/**
 * One live app's image in the grid and favorites, whose tiles have the same size. Kept only by
 * those views: no process cache, listener or view reference. [TileParts]' shaders and mask
 * matrices stay fixed; focus, corners and appearance are supplied separately at each draw.
 */
internal class SharedTileImage {
    private var app: HomeApp? = null
    private var width = 0
    private var height = 0
    private var parts: TileParts? = null
    private var waitsForPicture = false
    private var outdated = false

    fun followPreparing(app: HomeApp, tiles: PreparedTileImages<Bitmap>) {
        if (this.app != app) return
        if (tiles.preparing(app.launchable)) {
            waitsForPicture = true
        } else if (waitsForPicture) {
            waitsForPicture = false
            outdated = true
        }
    }

    fun read(
        app: HomeApp,
        images: AppImages<Bitmap>,
        tiles: PreparedTileImages<Bitmap>,
        painter: TilePainter,
        width: Int,
        height: Int,
    ): TileParts? {
        if (width <= 0 || height <= 0) return null
        if (this.app == app && this.width == width && this.height == height && !outdated) return parts
        this.app = app
        this.width = width
        this.height = height
        outdated = false
        // A damaged read can notify the screen synchronously. Mark this load current before it
        // does, so following that notification cannot read or render the same image a second time.
        parts = null
        val banner = bannerFor(app)
        val picture = banner as? Banner.Picture
        val prepared = picture?.let { tiles.read(app.launchable, it.drawing(TileSize(width, height))) }
        waitsForPicture = picture != null && prepared == null && tiles.preparing(app.launchable)
        parts = if (prepared != null) {
            painter.parts(prepared.image, prepared.seeThrough, prepared.shape, picture.look)
        } else {
            painter.parts(images.render(app, picture?.own ?: banner as Banner.Own, width, height))
        }
        return parts
    }
}

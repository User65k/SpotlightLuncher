package com.luncher.launcher.home

import android.view.KeyEvent
import android.view.View
import com.luncher.domain.apps.AppArrangements
import com.luncher.domain.apps.ArrangedApps
import com.luncher.domain.arrange.FavoriteMoveSession
import com.luncher.domain.layout.Direction

/** Keys and held-tile styling for the domain's two-line favorite move session. */
internal class FavoriteMoveMode(
    private val tiles: AppTilesView,
    private val normalBar: List<View>,
    private val title: View,
    private val hint: View,
    private val arrangements: AppArrangements,
    private val onEnd: () -> Unit,
) {
    private var session: FavoriteMoveSession? = null
    private var heldTile: AppTileView? = null
    private var okDown = false

    val active: Boolean get() = session != null

    fun start(arranged: ArrangedApps, tile: AppTileView) {
        if (active) return
        session = FavoriteMoveSession(arranged, tile.app)
        heldTile = tile
        tiles.favoriteRows = arranged.favorites.size to arranged.secondFavorites.size
        tiles.editingFavorites = true
        for (view in normalBar) view.visibility = View.GONE
        title.visibility = View.VISIBLE
        hint.visibility = View.VISIBLE
        okDown = false
        tile.requestFocus()
        tile.held = true
    }

    /** An OK release left over from the menu cannot put the favorite down. */
    fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val session = session ?: return false
        val direction = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> Direction.LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> Direction.RIGHT
            KeyEvent.KEYCODE_DPAD_UP -> Direction.UP
            KeyEvent.KEYCODE_DPAD_DOWN -> Direction.DOWN
            else -> null
        }
        return when {
            direction != null -> {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    val from = flattenedIndex(session)
                    if (session.move(direction)) {
                        tiles.moveFavoriteTile(from, flattenedIndex(session), session.first.size, session.second.size)
                    }
                }
                true
            }
            event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == KeyEvent.KEYCODE_ENTER ||
                event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    if (event.repeatCount == 0) okDown = true
                } else if (event.action == KeyEvent.ACTION_UP && okDown) end()
                true
            }
            event.keyCode == KeyEvent.KEYCODE_MENU -> true
            else -> false
        }
    }

    fun back() = end()

    fun end() {
        val session = session ?: return
        // A synchronous arrangement listener must still see this mode as active while saving.
        if (session.moved) arrangements.save(session.arrangement())
        this.session = null
        heldTile?.held = false
        heldTile = null
        tiles.editingFavorites = false
        okDown = false
        title.visibility = View.GONE
        hint.visibility = View.GONE
        for (view in normalBar) view.visibility = View.VISIBLE
        onEnd()
    }

    private fun flattenedIndex(session: FavoriteMoveSession): Int =
        session.heldIndex + if (session.heldRow == 0) 0 else session.first.size
}

package com.luncher.domain.arrange

import com.luncher.domain.apps.AppArrangement
import com.luncher.domain.apps.ArrangedApps
import com.luncher.domain.apps.HomeApp
import com.luncher.domain.layout.Direction

/**
 * Moves one shown favorite between two independently ordered lines. Horizontal arrows swap
 * neighbors, never wrap; Up from the second line or Down from the first inserts at the same
 * index, clamped to the destination's length, including an empty line. Inputs stay untouched.
 * Both live lists have room for every favorite from the start, so an arrow never grows them.
 */
class FavoriteMoveSession(private val arranged: ArrangedApps, app: HomeApp) {

    val held: HomeApp = app
    private val capacity = arranged.favorites.size + arranged.secondFavorites.size
    private val firstApps = ArrayList<HomeApp>(capacity).apply { addAll(arranged.favorites) }
    private val secondApps = ArrayList<HomeApp>(capacity).apply { addAll(arranged.secondFavorites) }

    /** Live read-only views of the session's lists; take a copy to keep a snapshot. */
    val first: List<HomeApp> get() = firstApps
    val second: List<HomeApp> get() = secondApps

    /** Logical line: 0 for the first, 1 for the second. */
    var heldRow: Int = if (held in firstApps) 0 else 1
        private set

    /** Index within the held line, not the flattened tile index. */
    var heldIndex: Int = (if (heldRow == 0) firstApps else secondApps).indexOf(held)
        private set

    /** True once any move succeeds, even if subsequent moves put the app back. */
    var moved: Boolean = false
        private set

    init {
        require(heldIndex >= 0) { "not a shown favorite: ${held.launchable}" }
    }

    /** Moves one step; false at a horizontal edge, above the first line or below the second. */
    fun move(direction: Direction): Boolean {
        val source = if (heldRow == 0) firstApps else secondApps
        when (direction) {
            Direction.LEFT, Direction.RIGHT -> {
                val to = heldIndex + if (direction == Direction.LEFT) -1 else 1
                if (to < 0 || to >= source.size) return false
                source[heldIndex] = source[to]
                source[to] = held
                heldIndex = to
            }
            Direction.UP, Direction.DOWN -> {
                if ((direction == Direction.UP && heldRow == 0) || (direction == Direction.DOWN && heldRow == 1)) return false
                val destination = if (heldRow == 0) secondApps else firstApps
                val to = minOf(heldIndex, destination.size)
                source.removeAt(heldIndex)
                destination.add(to, held)
                heldRow = 1 - heldRow
                heldIndex = to
            }
        }
        moved = true
        return true
    }

    /** A saved snapshot with hidden and absent favorites retained, and the grid unchanged. */
    fun arrangement(): AppArrangement = arranged.withFavorites(firstApps, secondApps)
}

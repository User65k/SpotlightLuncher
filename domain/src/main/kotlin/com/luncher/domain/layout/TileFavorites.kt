package com.luncher.domain.layout

/**
 * Two horizontal favorites lines, flattened first then second. Long lines scroll horizontally;
 * they never wrap. Rows start at the top and left, independent of the grid's alignment.
 * Outside editing empty lines take no height, so a lone second line is visually promoted.
 * Editing reserves both logical rows as insertion targets, without creating placeholder tiles.
 * [row] always reports the logical line (0 or 1), even when the second is visually promoted.
 * [indexToward] navigates existing tiles only; moving into an empty row belongs to
 * [com.luncher.domain.arrange.FavoriteMoveSession].
 */
class TileFavorites internal constructor(
    val firstCount: Int,
    val secondCount: Int,
    width: Int,
    height: Int,
    size: TileSize,
    private val gap: Int,
    nameRoom: Int,
    val editing: Boolean,
) : TileLayout, TileMoves {

    init {
        require(firstCount >= 0 && secondCount >= 0) { "favorites counts must not be negative" }
        require(nameRoom >= 0) { "nameRoom must not be negative: $nameRoom" }
        require(height >= 0) { "height must not be negative: $height" }
    }

    override val tileWidth: Int = size.width
    override val tileHeight: Int = size.height
    private val rowHeight = tileHeight + nameRoom
    private val rows = if (editing) 2 else (if (firstCount > 0) 1 else 0) + (if (secondCount > 0) 1 else 0)
    private val longest = maxOf(firstCount, secondCount)

    override val contentWidth: Int = maxOf(width.coerceAtLeast(0), if (longest == 0) 0 else longest * tileWidth + (longest - 1) * gap)
    override val contentHeight: Int = if (rows == 0) 0 else rows * rowHeight + (rows - 1) * gap

    override fun left(index: Int): Int = slot(index) / 2 * (tileWidth + gap)

    override fun top(index: Int): Int = if (row(index) == 0 || (!editing && firstCount == 0)) 0 else rowHeight + gap

    override fun row(index: Int): Int = if (index < firstCount) 0 else 1

    override fun slot(index: Int): Int = 2 * if (index < firstCount) index else index - firstCount

    override fun indexToward(index: Int, direction: Direction): Int? {
        val row = row(index)
        val column = if (row == 0) index else index - firstCount
        return when (direction) {
            Direction.LEFT -> if (column == 0) null else index - 1
            Direction.RIGHT -> if (column + 1 >= (if (row == 0) firstCount else secondCount)) null else index + 1
            Direction.UP -> if (row == 0 || firstCount == 0) null else minOf(column, firstCount - 1)
            Direction.DOWN -> if (row == 1 || secondCount == 0) null else firstCount + minOf(column, secondCount - 1)
        }
    }

    /** Whether no existing tile is reachable in [direction]; empty editing targets are not tiles. */
    fun atEdge(index: Int, direction: Direction): Boolean = when (direction) {
        Direction.LEFT -> index == 0 || index == firstCount
        Direction.RIGHT -> index == firstCount - 1 || index == firstCount + secondCount - 1
        Direction.UP -> index < firstCount || firstCount == 0
        Direction.DOWN -> index >= firstCount || secondCount == 0
    }
}

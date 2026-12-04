package com.luncher.launcher.home

import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.luncher.launcher.ui.ListEntry
import java.time.Duration
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

/** Grid regressions opt into the separate Apps page; ordinary startup stays on favorites. */
internal fun HomeActivity.openGridForTest(settleSlide: Boolean = true) {
    val body = findViewById<HomeBody>(R.id.home_body)
    val entry = findViewById<View>(R.id.home_apps_entry)
    if (findViewById<AppTilesView>(R.id.home_apps).childCount == 0) entry.performClick()
    else body.openGrid(entry, View.FOCUS_RIGHT)
    shadowOf(Looper.getMainLooper()).idle()
    if (settleSlide) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
        body.computeScroll()
        shadowOf(Looper.getMainLooper()).idle()
    }
}

/** The tile menu that shows now, or null. */
internal fun shownMenu(): TileMenu? = (ShadowDialog.getLatestDialog() as? TileMenu)?.takeIf { it.isShowing }

/** The menu's entries, in order. */
internal fun TileMenu.entries(): List<ListEntry> {
    val list = findViewById<LinearLayout>(R.id.home_tile_menu)
    return (0 until list.childCount).map { list.getChildAt(it) as ListEntry }
}

/** An entry's label, the text in it. */
internal val ListEntry.label: TextView get() = findViewById(R.id.home_tile_menu_label)

/** The menu's entries' labels, in order. */
internal fun TileMenu.labels(): List<String> = entries().map { it.label.text.toString() }

/** Starts moving this tile's app, as a long press of OK on it and then Move in its menu would. */
internal fun AppTileView.startMoving() {
    requestFocus()
    performLongClick()
    val menu = checkNotNull(shownMenu()) { "no menu" }
    menu.entries().single { it.label.text == context.getString(R.string.home_menu_move) }.performClick()
}

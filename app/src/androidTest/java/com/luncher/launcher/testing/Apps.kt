package com.luncher.launcher.testing

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.luncher.launcher.home.HomeActivity

/** Enter the real installed app grid from the empty default favorites page, with a remote key. */
fun UiDevice.openAppsGrid() {
    val luncher = InstrumentationRegistry.getInstrumentation().targetContext.packageName
    waitUntil(Until.hasObject(By.res(luncher, "home_apps_entry").focused(true)), 30_000L) {
        "The default favorites page's Apps entry didn't get the focus"
    }
    waitForFocus(HomeActivity::class.java)
    pressDPadRight()
    waitUntil(Until.hasObject(By.res(luncher, "home_apps").hasDescendant(By.focused(true))), 30_000L) {
        "Apps didn't open the grid with a focused tile"
    }
    waitForFocus(HomeActivity::class.java)
}

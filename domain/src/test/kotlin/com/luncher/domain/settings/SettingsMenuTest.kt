package com.luncher.domain.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsMenuTest {

    @Test
    fun `lists Luncher's own settings, then the system settings`() {
        assertEquals(
            listOf(SettingsEntry.HideApps, SettingsEntry.Appearance, SettingsEntry.Content, SettingsEntry.SystemSettings),
            settingsMenu(),
        )
    }

    @Test
    fun `offers TV content with Luncher's own settings before leaving for device settings`() {
        val menu = settingsMenu()
        assertEquals(SettingsEntry.Content, menu[menu.indexOf(SettingsEntry.SystemSettings) - 1])
    }

    @Test
    fun `lists each entry once`() {
        assertEquals(settingsMenu().distinct(), settingsMenu())
    }
}

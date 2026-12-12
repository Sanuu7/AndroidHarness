package com.kyrope.ahr.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceSupportTest {
    private val text = settingsTestStrings()

    private fun entry(query: String, minSdk: Int) =
        matchingSettingsEntries(query, text).firstOrNull { it.minSdk == minSdk }

    @Test
    fun `unreleased glass controls stay hidden at every Android version`() {
        assertTrue(matchingSettingsEntries("liquid glass", text).isEmpty())
        assertTrue(matchingSettingsEntries("frosted glass", text).isEmpty())
    }

    @Test
    fun `Android 8 sees newer platform features as unavailable but still findable`() {
        val found = entry("live activities", 36)
        assertNotNull("live activities should stay searchable", found)
        assertTrue(settingsAvailability(found!!, sdk = 26, hasVibrator = true) is SettingsAvailability.NeedsAndroid)
    }

    @Test
    fun `removed remaster appearance controls stay out of settings search`() {
        for (query in listOf("dynamic color", "wallpaper", "custom palette", "harness canvas", "glass")) {
            assertTrue("$query should not be advertised", matchingSettingsEntries(query, text).isEmpty())
        }
    }

    @Test
    fun `rumble needs a vibration motor rather than a newer Android`() {
        val rumble = matchingSettingsEntries("rumble", text).first { it.needsVibrator }
        assertEquals(SettingsAvailability.NoVibrator, settingsAvailability(rumble, sdk = 26, hasVibrator = false))
        assertEquals(SettingsAvailability.Available, settingsAvailability(rumble, sdk = 26, hasVibrator = true))
    }

    @Test
    fun `release names follow the API level`() {
        assertEquals("8.0", androidVersionName(26))
        assertEquals("12", androidVersionName(31))
        assertEquals("13", androidVersionName(33))
        assertEquals("16", androidVersionName(36))
        assertEquals("17", androidVersionName(37))
    }
}

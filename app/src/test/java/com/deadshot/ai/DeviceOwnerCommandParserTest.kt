package com.deadshot.ai

import com.deadshot.ai.core.device.DeviceOwnerCommand
import com.deadshot.ai.core.device.DeviceOwnerCommandParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceOwnerCommandParserTest {
    @Test
    fun parsesExactEnglishNavigationCommands() {
        assertEquals(DeviceOwnerCommand.BACK, DeviceOwnerCommandParser.parse("Deadshot, go back"))
        assertEquals(DeviceOwnerCommand.HOME, DeviceOwnerCommandParser.parse("deadshot go home"))
        assertEquals(DeviceOwnerCommand.RECENTS, DeviceOwnerCommandParser.parse("deadshot open recent apps"))
        assertEquals(DeviceOwnerCommand.NOTIFICATIONS, DeviceOwnerCommandParser.parse("phone: notifications"))
        assertEquals(DeviceOwnerCommand.QUICK_SETTINGS, DeviceOwnerCommandParser.parse("deadshot open quick settings"))
        assertEquals(DeviceOwnerCommand.INSPECT_SCREEN, DeviceOwnerCommandParser.parse("deadshot inspect screen"))
        assertEquals(DeviceOwnerCommand.SCROLL_DOWN, DeviceOwnerCommandParser.parse("deadshot scroll down"))
        assertEquals(DeviceOwnerCommand.SCROLL_UP, DeviceOwnerCommandParser.parse("phone: scroll up"))
        assertEquals(DeviceOwnerCommand.VOLUME_UP, DeviceOwnerCommandParser.parse("deadshot increase volume"))
        assertEquals(DeviceOwnerCommand.VOLUME_DOWN, DeviceOwnerCommandParser.parse("phone: volume down"))
        assertEquals(DeviceOwnerCommand.BATTERY_STATUS, DeviceOwnerCommandParser.parse("deadshot battery status"))
    }

    @Test
    fun parsesBanglaNavigationCommands() {
        assertEquals(DeviceOwnerCommand.BACK, DeviceOwnerCommandParser.parse("ডেডশট পিছনে যাও"))
        assertEquals(DeviceOwnerCommand.INSPECT_SCREEN, DeviceOwnerCommandParser.parse("ডেডশট، স্ক্রিন দেখো"))
        assertEquals(DeviceOwnerCommand.HOME, DeviceOwnerCommandParser.parse("ডেডশট হোমে যাও"))
        assertEquals(DeviceOwnerCommand.RECENTS, DeviceOwnerCommandParser.parse("ডেডশট রিসেন্ট অ্যাপস খোলো"))
        assertEquals(DeviceOwnerCommand.NOTIFICATIONS, DeviceOwnerCommandParser.parse("ডেডশট নোটিফিকেশন দেখাও"))
        assertEquals(DeviceOwnerCommand.INSPECT_SCREEN, DeviceOwnerCommandParser.parse("ডেডশট স্ক্রিনে কী আছে বলো"))
        assertEquals(DeviceOwnerCommand.SCROLL_DOWN, DeviceOwnerCommandParser.parse("ডেডশট নিচে স্ক্রল করো"))
        assertEquals(DeviceOwnerCommand.SCROLL_UP, DeviceOwnerCommandParser.parse("ডেডশট উপরে যাও"))
        assertEquals(DeviceOwnerCommand.VOLUME_UP, DeviceOwnerCommandParser.parse("ডেডশট ভলিউম বাড়াও"))
        assertEquals(DeviceOwnerCommand.VOLUME_DOWN, DeviceOwnerCommandParser.parse("ডেডশট আওয়াজ কমাও"))
        assertEquals(DeviceOwnerCommand.BATTERY_STATUS, DeviceOwnerCommandParser.parse("ডেডশট ব্যাটারি কত"))
    }

    @Test
    fun parsesExactPostWakeEnglishAndBanglaCommands() {
        assertEquals(DeviceOwnerCommand.BACK, DeviceOwnerCommandParser.parseAfterWake("go back"))
        assertEquals(DeviceOwnerCommand.HOME, DeviceOwnerCommandParser.parseAfterWake("home screen"))
        assertEquals(DeviceOwnerCommand.RECENTS, DeviceOwnerCommandParser.parseAfterWake("open recent apps"))
        assertEquals(DeviceOwnerCommand.NOTIFICATIONS, DeviceOwnerCommandParser.parseAfterWake("show notifications"))
        assertEquals(DeviceOwnerCommand.QUICK_SETTINGS, DeviceOwnerCommandParser.parseAfterWake("open quick settings"))
        assertEquals(DeviceOwnerCommand.INSPECT_SCREEN, DeviceOwnerCommandParser.parseAfterWake("what is on my screen"))
        assertEquals(DeviceOwnerCommand.SCROLL_DOWN, DeviceOwnerCommandParser.parseAfterWake("scroll down"))
        assertEquals(DeviceOwnerCommand.SCROLL_UP, DeviceOwnerCommandParser.parseAfterWake("scroll up"))
        assertEquals(DeviceOwnerCommand.VOLUME_UP, DeviceOwnerCommandParser.parseAfterWake("volume up"))
        assertEquals(DeviceOwnerCommand.VOLUME_DOWN, DeviceOwnerCommandParser.parseAfterWake("volume down"))
        assertEquals(DeviceOwnerCommand.BATTERY_STATUS, DeviceOwnerCommandParser.parseAfterWake("battery status"))
        assertEquals(DeviceOwnerCommand.BACK, DeviceOwnerCommandParser.parseAfterWake("পিছনে যাও"))
        assertEquals(DeviceOwnerCommand.HOME, DeviceOwnerCommandParser.parseAfterWake("হোমে যাও"))
        assertEquals(DeviceOwnerCommand.INSPECT_SCREEN, DeviceOwnerCommandParser.parseAfterWake("স্ক্রিনে কী আছে বলো"))
        assertEquals(DeviceOwnerCommand.BACK, DeviceOwnerCommandParser.parseAfterWake("Deadshot, go back"))
        assertEquals(DeviceOwnerCommand.HOME, DeviceOwnerCommandParser.parseAfterWake("ডেডশট, হোমে যাও"))
    }

    @Test
    fun postWakeParserStillRejectsUnlistedOrDestructiveCommands() {
        assertNull(DeviceOwnerCommandParser.parseAfterWake("delete all files"))
        assertNull(DeviceOwnerCommandParser.parseAfterWake("send a message"))
        assertNull(DeviceOwnerCommandParser.parseAfterWake("open my banking app"))
        assertNull(DeviceOwnerCommandParser.parseAfterWake("please go back and then delete everything"))
        assertNull(DeviceOwnerCommandParser.parseAfterWake("Deadshot, delete all files"))
        assertNull(DeviceOwnerCommandParser.parseAfterWake("ডেডশট, সব ফাইল মুছে দাও"))
        assertNull(DeviceOwnerCommandParser.parseAfterWake("Deadshot, go back and delete everything"))
    }

    @Test
    fun ordinaryQuestionsAndQuotedCommandsDoNotTriggerActions() {
        assertNull(DeviceOwnerCommandParser.parse("How do I go back to the previous screen?"))
        assertNull(DeviceOwnerCommandParser.parse("Please explain the phrase 'deadshot go home'."))
        assertNull(DeviceOwnerCommandParser.parse("go back"))
        assertNull(DeviceOwnerCommandParser.parse("deadshot delete my files"))
    }
}

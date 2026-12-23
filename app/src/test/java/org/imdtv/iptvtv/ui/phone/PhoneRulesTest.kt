package org.imdtv.iptvtv.ui.phone

import org.imdtv.iptvtv.data.settings.AppSettings
import org.imdtv.iptvtv.ui.*
import org.junit.Assert.*
import org.junit.Test

class PhoneRulesTest {
    @Test fun askedOnANewInstallAndOnceOnPhones() {
        assertTrue(DeviceChoice.asks(tv = true, newInstall = true)); assertTrue(DeviceChoice.asks(tv = false, newInstall = false))
        assertFalse("a TV in use stays as it is", DeviceChoice.asks(tv = true, newInstall = false))
    }

    @Test fun phonesOpenOnHome() {
        assertEquals(listOf(Screen.Home), startStack(true, AppSettings(lastLiveChannelId = 5, homeOn = false), true, phone = true))
        assertEquals(listOf(Screen.Setup()), startStack(false, AppSettings(), false, phone = true))
    }

    @Test fun bottomBar() {
        assertEquals(PhoneTab.entries.toList(), phoneTabs(vod = true, sports = true))
        assertEquals(listOf(PhoneTab.HOME, PhoneTab.LIVE, PhoneTab.GUIDE), phoneTabs(vod = false, sports = false))
        assertEquals(PhoneTab.GUIDE, phoneTab(Screen.Live, guide = true)); assertEquals(PhoneTab.LIVE, phoneTab(Screen.Live, guide = false))
        assertNull(phoneTab(Screen.Search, guide = false))
    }

    @Test fun swipingAcrossSkips() {
        val hour = 3_600_000L
        assertEquals(600_000 + 90_000, swipeTo(600_000, 500f, 1000f, hour))
        assertEquals("never before the start", 0, swipeTo(10_000, -900f, 1000f, hour))
        assertEquals("nor past the end", hour, swipeTo(hour - 5_000, 900f, 1000f, hour))
        assertEquals("a stream without a length stays put", 7L, swipeTo(7, 900f, 1000f, 0))
    }

    @Test fun times() { assertEquals("1:02:03", timeLabel(3_723_000)); assertEquals("0:09", timeLabel(9_400)) }
}
